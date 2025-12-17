package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.dto.WorkerJobStatusUpdate;
import com.java.bukae.studio.service.StudioService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobRabbitListener {

    private final StudioService studioService;

    /**
     * Python Worker -> Spring Boot (Status Update)
     */
    @RabbitListener(queues = "${rabbitmq.status.queue.name}")
    public void handleWorkerStatusUpdate(WorkerJobStatusUpdate update) {
        try {
            log.info("🐰 [RabbitMQ] Status Update Received - JobID: {}, Status: {}",
                    update.getJobId(), update.getStatus());

            StudioJobStatusUpdateRequest serviceRequest = new StudioJobStatusUpdateRequest();
            serviceRequest.setStatus(update.getStatus());
            serviceRequest.setProgressDetail(update.getProgressDetail());
            serviceRequest.setResultVideoUrl(update.getResultVideoUrl());
            serviceRequest.setErrorMessage(update.getErrorMessage());

            studioService.updateStudioJobStatus(update.getJobId(), serviceRequest);

        } catch (Exception e) {
            log.error("❌ [RabbitMQ] Status Update Failed - JobID: {}", update.getJobId(), e);
            // 예외를 던져야 RabbitMQ가 Retry를 시도하거나 DLQ로 보냅니다.
            throw e;
        }
    }
}