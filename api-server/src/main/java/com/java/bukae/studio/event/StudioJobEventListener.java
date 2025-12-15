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
     * @Async를 붙여서 메인 스레드(HTTP 응답)를 블로킹하지 않고 별도 스레드에서 전송할 수도 있음.
     */
    @Async // (선택사항) 메시지 전송 지연이 사용자 응답에 영향을 주지 않게 함
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobCreated(StudioJobCreatedEvent event) {
        try {
            log.info("📨 [Event] 작업 생성 확정. Worker 큐로 메시지 전송 - JobID: {}", event.studioJob().getId());
            studioMessageProducer.sendJobRequest(event.studioJob(), event.request());
        } catch (Exception e) {
            log.error("❌ [Event] Worker 메시지 전송 실패 - JobID: {}", event.studioJob().getId(), e);
            // 여기서 실패하면 DB는 이미 커밋됨.
            // 실무에서는 Retry 로직이나 Dead Letter Queue 처리가 필요할 수 있음.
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
     */
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {
        var job = event.studioJob();

        if (job.getStatus() == StudioJobStatus.COMPLETED && job.getResultVideoUrl() != null) {
            log.info("🎉 [Event] 작업 완료! Video 자산 생성 시작 - JobID: {}", job.getId());
            try {
                VideoEncodingRequestDto payload = job.getRequestPayload();

                String title = "제목 없음";
                String description = "";
                String partnersLink = null;
                PlatformType platformType = null;

                if (payload != null) {
                    title = payload.videoTitle() != null ? payload.videoTitle() : title;
                    description = payload.description() != null ? payload.description() : "";

                    MetadataDto meta = payload.metadata();
                    if (meta != null) {
                        partnersLink = meta.partnersLink();
                        String mallStr = meta.mallType();
                        if (mallStr != null && !mallStr.isBlank()) {
                            platformType = PlatformType.from(mallStr);
                        }
                    }
                }

                videoService.saveVideoResult(
                        job.getUserId(),
                        job.getId(),
                        job.getResultVideoUrl(),
                        title,
                        description,
                        partnersLink,
                        platformType
                );

            } catch (Exception e) {
                log.error("❌ [Event] Video 엔티티 생성 실패 - JobID: {}", job.getId(), e);
            }
        }
    }
}