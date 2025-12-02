package com.java.bukae.studio.event;

import com.java.bukae.config.RabbitMQConfig;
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
public class StudioJobStatusListener {

    private final StudioService studioService;

    @RabbitListener(queues = RabbitMQConfig.WORKER_STATUS_IN_QUEUE)
    public void handleWorkerStatusUpdate(WorkerJobStatusUpdate update) {
        log.info("Received worker status update for job {}: {}", update.getJobId(), update.getStatus());

        // 예외가 발생하면 밖으로 던져서 RabbitMQ가 NACK 처리를 하도록 해야 함.
        StudioJobStatusUpdateRequest serviceRequest = new StudioJobStatusUpdateRequest();
        serviceRequest.setStatus(update.getStatus());
        serviceRequest.setProgressDetail(update.getProgressDetail());
        serviceRequest.setResultVideoUrl(update.getResultVideoUrl());
        serviceRequest.setErrorMessage(update.getErrorMessage());

        studioService.updateStudioJobStatus(update.getJobId(), serviceRequest);
    }
}