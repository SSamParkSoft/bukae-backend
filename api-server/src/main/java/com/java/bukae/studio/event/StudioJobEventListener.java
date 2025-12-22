package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.StudioJobDetailResponse;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.producer.StudioMessageProducer;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * [스튜디오 이벤트 핸들러]
 * 핵심 역할: 비동기 메시지 발송(RabbitMQ), 실시간 알림(WS), 타 도메인 연동(VideoService)
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final StudioJobRepository studioJobRepository;
    private final StudioMessageProducer studioMessageProducer;
    private final SimpMessagingTemplate messagingTemplate;
    private final VideoService videoService;

    /**
     * 1. 작업 생성 확정 시 외부 Worker(Python/GPU) 서버로 작업을 전달합니다.
     * &#064;Async:  네트워크 I/O 병목이 HTTP 응답 스레드를 점유하지 않도록 별도 스레드에서 실행
     * TransactionPhase.AFTER_COMMIT: DB 저장이 확실히 끝난 뒤에만 메시지를 발송 (데이터 정합성)
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobCreated(StudioJobCreatedEvent event) {
        try {
            log.info("📨 [Event] MQ 메시지 발행 시작 - JobID: {}", event.studioJob().getId());
            studioMessageProducer.sendJobRequest(event.studioJob(), event.request());
        } catch (Exception e) {
            // [실무 팁] 여기서 실패 시 Dead Letter Queue로 보내거나 수동 복구 로그를 상세히 남겨야 함
            log.error("❌ [Event] MQ 발행 중 심각한 오류 발생 - JobID: {}", event.studioJob().getId(), e);
        }
    }

    /**
     * 2. 작업 상태 변경 시 웹소켓을 통해 클라이언트에게 실시간 진행률을 알립니다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobStatusChange(StudioJobStatusChangedEvent event) {
        String jobId = event.studioJob().getId().toString();
        try {
            log.debug("📡 [Event] 웹소켓 알림 전송 - JobID: {}, Status: {}", jobId, event.studioJob().getStatus());
            messagingTemplate.convertAndSend(
                    "/topic/studio.jobs." + jobId,
                    StudioJobDetailResponse.from(event.studioJob())
            );
        } catch (Exception e) {
            // 웹소켓 전송 실패는 비즈니스 로직에 치명적이지 않으므로 Warn 로그만 기록
            log.warn("⚠️ [Event] WebSocket 알림 실패 - JobID: {}", jobId, e);
        }
    }

    /**
     * 3. 작업이 최종 완료(COMPLETED)된 경우, Video 도메인에 결과물을 자산으로 등록합니다.
     * 이 작업은 '완료' 상태로 DB 커밋이 완료된 직후 단 한 번만 실행됩니다.
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {
        StudioJob job = studioJobRepository.findById(event.studioJob().getId())
                .orElseThrow();

        // ❌ 완료 아님
        if (job.getStatus() != StudioJobStatus.COMPLETED) {
            return;
        }

        // ❌ URL 없음 (중요)
        if (job.getResultVideoUrl() == null) {
            log.warn("⚠️ [STUDIO][VIDEO] COMPLETED 상태이나 결과 URL 없음 - Job: {}", job.getId());
            return;
        }

        // 🔁 멱등 가드
        if (job.isVideoCreated()) {
            log.info("🔁 [STUDIO][VIDEO] 이미 Video 자산 생성됨 - Job: {}", job.getId());
            return;
        }

        try {
            log.info("🎉 [STUDIO][VIDEO] 영상 자산 생성 시작 - Job: {}", job.getId());

            VideoEncodingRequestDto payload = job.getRequestPayload();

            videoService.saveVideoResult(
                    job.getUserId(),
                    job.getId(),
                    job.getResultVideoUrl(),
                    extractValue(payload, VideoEncodingRequestDto::videoTitle, "제목 없음"),
                    extractValue(payload, VideoEncodingRequestDto::description, ""),
                    extractMetadata(payload, MetadataDto::partnersLink),
                    extractPlatform(payload),
                    payload != null && payload.sequence() != null ? payload.sequence() : 0L
            );

            job.markVideoCreated();

            log.info("✅ [STUDIO][VIDEO] 영상 자산 생성 완료 - Job: {}", job.getId());

        } catch (Exception e) {
            log.error("❌ [STUDIO][VIDEO][CRITICAL] 영상 자산 생성 실패 (수동 복구 필요) - Job: {}", job.getId(), e);
        }
    }


    // --- 데이터 추출 가독성을 위한 유틸리티 로직 ---

    private <T> T extractValue(VideoEncodingRequestDto p, java.util.function.Function<VideoEncodingRequestDto, T> mapper, T defaultValue) {
        return (p != null && mapper.apply(p) != null) ? mapper.apply(p) : defaultValue;
    }

    private String extractMetadata(VideoEncodingRequestDto p, java.util.function.Function<com.java.bukae.studio.dto.encoding.config.MetadataDto, String> mapper) {
        if (p == null || p.metadata() == null) return null;
        return mapper.apply(p.metadata());
    }

    private PlatformType extractPlatform(VideoEncodingRequestDto p) {
        if (p == null || p.metadata() == null || p.metadata().mallType() == null) return null;
        return PlatformType.from(p.metadata().mallType());
    }
}