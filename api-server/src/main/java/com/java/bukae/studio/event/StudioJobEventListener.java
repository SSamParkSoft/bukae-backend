package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.StudioJobDetailResponse;
import com.java.bukae.studio.entity.StudioJobStatus;
import com.java.bukae.video.service.VideoService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.messaging.simp.SimpMessagingTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobEventListener {

    private final SimpMessagingTemplate messagingTemplate;
    private final VideoService videoService; // [추가] 영상 생성 서비스 주입

    // 1. 웹소켓 알림 전송 (Entity -> DTO 변환 적용)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleStudioJobStatusChange(StudioJobStatusChangedEvent event) {
        var studioJob = event.getStudioJob();
        var jobId = studioJob.getId().toString();

        // [수정] Entity를 그대로 보내지 않고 DTO로 변환하여 전송
        StudioJobDetailResponse response = StudioJobDetailResponse.from(studioJob);

        messagingTemplate.convertAndSend("/topic/studio/jobs/" + jobId, response);
    }

    // 2. [추가] 작업 완료 시 Video 엔티티 생성 로직 (Service 이사옴)
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void createVideoEntityOnComplete(StudioJobStatusChangedEvent event) {
        var job = event.getStudioJob();

        // 작업이 '성공(COMPLETED)' 했고, 결과 URL이 있을 때만 실행
        if (job.getStatus() == StudioJobStatus.COMPLETED && job.getResultVideoUrl() != null) {
            log.info("Job {} completed. Creating Video entity.", job.getId());
            try {
                String title = "Generated Video for Job " + job.getId();
                // VideoService 호출 (StudioService와 VideoService의 의존성을 끊음)
                videoService.createVideo(title, job.getResultVideoUrl(), job.getId());
            } catch (Exception e) {
                log.error("Failed to create Video entity for Job {}", job.getId(), e);
            }
        }
    }
}