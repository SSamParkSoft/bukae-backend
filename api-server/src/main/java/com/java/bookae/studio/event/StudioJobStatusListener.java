package com.java.bookae.studio.event;

import com.java.bookae.config.RabbitMQConfig;
import com.java.bookae.studio.dto.StudioJobStatusUpdateRequest;
import com.java.bookae.studio.dto.WorkerJobStatusUpdate;
import com.java.bookae.studio.service.StudioService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobStatusListener {

    private final StudioService studioService;

    @RabbitListener(queues = RabbitMQConfig.WORKER_STATUS_IN_QUEUE)
    public void handleWorkerStatusUpdate(WorkerJobStatusUpdate update) {
        log.info("Received worker status update for job {}: {}", update.getJobId(), update.getStatus());
        try {
            StudioJobStatusUpdateRequest serviceRequest = new StudioJobStatusUpdateRequest();
            serviceRequest.setStatus(update.getStatus());
            serviceRequest.setProgressDetail(update.getProgressDetail());
            serviceRequest.setResultVideoUrl(update.getResultVideoUrl());
            serviceRequest.setErrorMessage(update.getErrorMessage());

            studioService.updateStudioJobStatus(update.getJobId(), serviceRequest);
        } catch (Exception e) {
            log.error("Error processing worker status update for job {}", update.getJobId(), e);
            // Depending on the error, we might want to throw an exception to trigger a nack
            // and send the message to the DLQ.
            // For now, just logging.
        }
    }
}
