package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.StudioJobDetailResponse;
import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.producer.StudioMessageProducer;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final StudioMessageProducer studioMessageProducer;
    private final SimpMessagingTemplate messagingTemplate;
    private final VideoService videoService;

    /**
     * [이벤트 1] 작업 생성 완료(Commit) -> RabbitMQ 메시지 발송
     * @Async를 붙여서 메인 스레드(HTTP 응답)를 블로킹하지 않고 별도 스레드에서 전송
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobCreated(StudioJobCreatedEvent event) {
        try {
            log.info("📨 [Event] 작업 생성 확정. Worker 큐로 메시지 전송 - JobID: {}", event.studioJob().getId());
            studioMessageProducer.sendJobRequest(event.studioJob(), event.request());
        } catch (Exception e) {
            log.error("❌ [Event] Worker 메시지 전송 실패 - JobID: {}", event.studioJob().getId(), e);
            // 메시지 전송 실패 시 처리 로직 (Retry 등) 필요 가능성 있음
        }
    }

    /**
     * [이벤트 2] 작업 상태 변경 -> 웹소켓 알림 전송
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobStatusChange(StudioJobStatusChangedEvent event) {
        var studioJob = event.studioJob();
        var jobId = studioJob.getId().toString();

        try {
            StudioJobDetailResponse response = StudioJobDetailResponse.from(studioJob);
            messagingTemplate.convertAndSend("/topic/studio/jobs/" + jobId, response);
            log.debug("📡 [WebSocket] 상태 알림 전송 - JobID: {}, Status: {}", jobId, studioJob.getStatus());
        } catch (Exception e) {
            log.warn("⚠️ [WebSocket] 알림 전송 실패 (비즈니스 로직 영향 없음)", e);
        }
    }

    /**
     * [이벤트 3] 작업 완료(COMPLETED) -> Video 엔티티(자산) 생성
     * 변경점: Payload에 담긴 sequence(번호표)를 추출하여 Service로 전달
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {
        var job = event.studioJob();

        // 작업이 '완료' 상태이고 결과 URL이 존재할 때만 실행
        if (job.getStatus() == StudioJobStatus.COMPLETED && job.getResultVideoUrl() != null) {
            log.info("🎉 [Event] 작업 완료! Video 자산 생성 시작 - JobID: {}", job.getId());
            try {
                VideoEncodingRequestDto payload = job.getRequestPayload();

                String title = "제목 없음";
                String description = "";
                String partnersLink = null;
                PlatformType platformType = null;
                Long sequence = 0L; // 기본값 (Payload에 없을 경우 대비)

                if (payload != null) {
                    title = payload.videoTitle() != null ? payload.videoTitle() : title;
                    description = payload.description() != null ? payload.description() : "";

                    // [핵심] 프론트엔드에서 예약했던 순번 추출
                    if (payload.sequence() != null) {
                        sequence = payload.sequence();
                    }

                    MetadataDto meta = payload.metadata();
                    if (meta != null) {
                        partnersLink = meta.partnersLink();
                        String mallStr = meta.mallType();
                        if (mallStr != null && !mallStr.isBlank()) {
                            platformType = PlatformType.from(mallStr);
                        }
                    }
                }

                // VideoService 호출 (이미 발급된 sequence 전달)
                videoService.saveVideoResult(
                        job.getUserId(),
                        job.getId(),
                        job.getResultVideoUrl(),
                        title,
                        description,
                        partnersLink,
                        platformType,
                        sequence
                );

            } catch (Exception e) {
                log.error("❌ [Event] Video 엔티티 생성 실패 - JobID: {}", job.getId(), e);
            }
        }
    }
}