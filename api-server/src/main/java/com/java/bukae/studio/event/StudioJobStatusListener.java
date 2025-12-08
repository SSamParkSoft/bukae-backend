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
public class StudioJobStatusListener {

    private final StudioService studioService;

    /**
     * Python Worker 로부터 작업 상태 변경 알림을 수신합니다.
     * Queue Name: application.yml의 rabbitmq.status.queue.name 값
     */
    @RabbitListener(queues = "${rabbitmq.status.queue.name}")
    public void handleWorkerStatusUpdate(WorkerJobStatusUpdate update) {
        try {
            log.info("📨 [RabbitMQ] Status Update Received - JobID: {}, Status: {}",
                    update.getJobId(), update.getStatus());

            // 1. Worker용 DTO -> Service용 DTO 변환
            // (progressDetail이 둘 다 Map 타입이므로 그대로 전달 가능)
            StudioJobStatusUpdateRequest serviceRequest = new StudioJobStatusUpdateRequest();
            serviceRequest.setStatus(update.getStatus());
            serviceRequest.setProgressDetail(update.getProgressDetail()); // Map<String, Object>
            serviceRequest.setResultVideoUrl(update.getResultVideoUrl());
            serviceRequest.setErrorMessage(update.getErrorMessage());

            // 2. 서비스 로직 호출 (DB 업데이트 및 알림 이벤트 발행)
            studioService.updateStudioJobStatus(update.getJobId(), serviceRequest);

            log.info("✅ [RabbitMQ] Status Update Processed - JobID: {}", update.getJobId());

        } catch (Exception e) {
            // [중요] 에러 로그를 남기고 예외를 다시 던져서 RabbitMQ가 NACK(처리 실패) 처리하도록 함
            log.error("❌ [RabbitMQ] Failed to process status update - JobID: {}", update.getJobId(), e);
            throw e;
        }
    }
}