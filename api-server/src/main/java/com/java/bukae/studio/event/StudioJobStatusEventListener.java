package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.encoding.config.MetadataDto;
import com.java.bukae.studio.dto.encoding.request.VideoEncodingRequestDto;
import com.java.bukae.studio.entity.PlatformType;
import com.java.bukae.studio.entity.StudioJob;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.studio.repository.StudioJobRepository;
import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.Objects;

/**
 * <h2>StudioJob 상태 이벤트 리스너</h2>
 *
 * <p>
 * StudioJob 상태 변경 이후의 후처리 로직을 담당합니다.
 * 현재는 COMPLETED 이후 Video 도메인 자산 생성만 처리합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobStatusEventListener {

    private final StudioJobRepository studioJobRepository;
    private final VideoService videoService;
    private final SlackWebhookService slackWebhookService;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {

        StudioJob job = studioJobRepository.findById(Objects.requireNonNull(event.studioJob().getId()))
                .orElseThrow();

        if (job.getStatus() != StudioJobStatus.COMPLETED) {
            return;
        }

        if (job.getResultVideoUrl() == null) {
            log.warn("⚠️ [STUDIO][VIDEO] COMPLETED 상태이나 결과 URL 누락 - JobID: {}", job.getId());
            return;
        }

        if (job.isVideoCreated()) {
            log.info("🔁 [STUDIO][VIDEO] 이미 Video 자산 생성됨 - JobID: {}", job.getId());
            return;
        }

        try {
            log.info("🎉 [STUDIO][VIDEO] 영상 자산 생성 시작 - JobID: {}", job.getId());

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

            job.markVideoCreated();

            log.info("✅ [STUDIO][VIDEO] 영상 자산 생성 완료 - JobID: {}", job.getId());

        } catch (Exception e) {
            String errorMessage = e.getMessage() == null || e.getMessage().isBlank()
                    ? e.getClass().getSimpleName()
                    : e.getClass().getSimpleName() + ": " + e.getMessage();

            job.markVideoCreationFailed(errorMessage);
            studioJobRepository.save(job);

            slackWebhookService.sendCriticalAlert(
                    "Studio 영상 자산 생성 실패",
                    errorMessage,
                    java.util.Map.of(
                            "Job ID", job.getId().toString(),
                            "User ID", job.getUserId().toString(),
                            "Result URL", job.getResultVideoUrl()
                    )
            );

            log.error("❌ [STUDIO][VIDEO] 자산 생성 실패 - JobID: {} (복구 정보 저장 완료)", job.getId(), e);
        }
    }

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
