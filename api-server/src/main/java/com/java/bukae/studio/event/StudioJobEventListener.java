package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.producer.StudioMessageProducer;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import java.util.Objects;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * <h2>StudioJob 도메인 이벤트 리스너</h2>
 *
 * <p>
 * 이 컴포넌트는 StudioJob 도메인에서 발생한 이벤트를 수신하여
 * <b>외부 시스템 연동 및 후처리 로직</b>을 담당합니다.
 * </p>
 *
 * <h3>책임 범위</h3>
 * <ul>
 * <li>작업 생성 확정 후 MQ(RabbitMQ)를 통한 Worker 작업 전달</li>
 * <li>작업 완료 시 Video 도메인과의 자산 생성 연동</li>
 * </ul>
 *
 * <h3>설계 원칙</h3>
 * <ul>
 * <li>트랜잭션 커밋 이후에만 외부 시스템 호출 (AFTER_COMMIT)</li>
 * <li>서비스 계층과 외부 연동 로직 분리</li>
 * <li>WebSocket / SSE / Notification 로직과 완전 분리</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final StudioJobRepository studioJobRepository;
    private final StudioMessageProducer studioMessageProducer;
    private final VideoService videoService;

    /**
     * <h3>1. 작업 생성 확정 이벤트 처리</h3>
     *
     * <p>
     * StudioJob이 DB에 정상적으로 커밋된 이후,
     * 외부 Worker(Python / GPU 서버)에게 영상 생성 작업을 전달합니다.
     * </p>
     *
     * <h4>핵심 포인트</h4>
     * <ul>
     * <li>@Async: 네트워크 I/O로 인해 HTTP 응답 스레드를 점유하지 않도록 비동기 처리</li>
     * <li>AFTER_COMMIT: DB 정합성이 보장된 이후에만 MQ 발행</li>
     * </ul>
     */
    @Async
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobCreated(StudioJobCreatedEvent event) {
        try {
            log.info("📨 [STUDIO-EVENT] MQ 작업 요청 발행 - JobID: {}",
                    event.studioJob().getId());

            studioMessageProducer.sendJobRequest(
                    event.studioJob(),
                    event.request());

        } catch (Exception e) {
            /*
             * [실무 주의사항]
             * - MQ 발행 실패는 즉시 사용자에게 노출되지 않음
             * - DLQ(Dead Letter Queue) 또는 운영 알림을 통해 수동 복구 필요
             */
            log.error("❌ [STUDIO-EVENT] MQ 발행 실패 - JobID: {}",
                    event.studioJob().getId(), e);
        }
    }

    /**
     * <h3>2. 작업 완료 후 Video 도메인 연동</h3>
     *
     * <p>
     * StudioJob이 COMPLETED 상태로 확정된 직후,
     * 결과 영상 URL을 기반으로 Video 도메인에 자산을 생성합니다.
     * </p>
     *
     * <h4>트랜잭션 전략</h4>
     * <ul>
     * <li>REQUIRES_NEW: Studio 트랜잭션과 완전히 분리</li>
     * <li>Video 자산 생성 실패가 StudioJob 상태에 영향을 주지 않도록 설계</li>
     * </ul>
     *
     * <h4>멱등성 보장</h4>
     * <ul>
     * <li>이미 Video가 생성된 경우 재처리 방지</li>
     * </ul>
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {

        StudioJob job = studioJobRepository.findById(Objects.requireNonNull(event.studioJob().getId()))
                .orElseThrow();

        // 1️⃣ COMPLETED 상태가 아니면 처리하지 않음
        if (job.getStatus() != StudioJobStatus.COMPLETED) {
            return;
        }

        // 2️⃣ 결과 영상 URL 필수
        if (job.getResultVideoUrl() == null) {
            log.warn("⚠️ [STUDIO][VIDEO] COMPLETED 상태이나 결과 URL 누락 - JobID: {}",
                    job.getId());
            return;
        }

        // 3️⃣ 멱등성 가드 (중복 자산 생성 방지)
        if (job.isVideoCreated()) {
            log.info("🔁 [STUDIO][VIDEO] 이미 Video 자산 생성됨 - JobID: {}",
                    job.getId());
            return;
        }

        try {
            log.info("🎉 [STUDIO][VIDEO] 영상 자산 생성 시작 - JobID: {}",
                    job.getId());

            VideoEncodingRequestDto payload = job.getRequestPayload();

            videoService.saveVideoResult(
                    job.getUserId(),
                    job.getId(),
                    job.getResultVideoUrl(),
                    extractValue(payload, VideoEncodingRequestDto::videoTitle, "제목 없음"),
                    extractValue(payload, VideoEncodingRequestDto::description, ""),
                    extractMetadata(payload, MetadataDto::partnersLink),
                    extractPlatform(payload),
                    payload != null && payload.sequence() != null ? payload.sequence() : 0L);

            // 자산 생성 완료 플래그 (재처리 방지)
            job.markVideoCreated();

            log.info("✅ [STUDIO][VIDEO] 영상 자산 생성 완료 - JobID: {}",
                    job.getId());

        } catch (Exception e) {
            /*
             * [CRITICAL]
             * - Video 자산 생성 실패는 자동 복구가 어려움
             * - 운영 개입 또는 재처리 배치 필요
             */
            log.error("❌ [STUDIO][VIDEO] 자산 생성 실패 (수동 복구 필요) - JobID: {}",
                    job.getId(), e);
        }
    }

    // ===========================
    // 데이터 추출 유틸리티 메서드
    // ===========================

    private <T> T extractValue(
            VideoEncodingRequestDto payload,
            java.util.function.Function<VideoEncodingRequestDto, T> mapper,
            T defaultValue) {
        return (payload != null && mapper.apply(payload) != null)
                ? mapper.apply(payload)
                : defaultValue;
    }

    private String extractMetadata(
            VideoEncodingRequestDto payload,
            java.util.function.Function<MetadataDto, String> mapper) {
        if (payload == null || payload.metadata() == null) {
            return null;
        }
        return mapper.apply(payload.metadata());
    }

    private PlatformType extractPlatform(VideoEncodingRequestDto payload) {
        if (payload == null || payload.metadata() == null || payload.metadata().mallType() == null) {
            return null;
        }
        return PlatformType.from(payload.metadata().mallType());
    }
}
