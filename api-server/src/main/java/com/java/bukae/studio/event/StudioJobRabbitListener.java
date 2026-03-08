package com.java.bukae.studio.event;

import com.java.bukae.studio.dto.message.WorkerJobStatusUpdate;
import com.java.bukae.studio.dto.request.StudioJobStatusUpdateRequest;
import com.java.bukae.studio.service.StudioService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * [스튜디오 작업 상태 수신 리스너]
 * 역할: Python Worker 로부터 전달받은 작업 진행 상태 및 결과 데이터를
 * Spring Boot 도메인 서비스로 전달하여 DB 상태를 동기화합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class StudioJobRabbitListener {

    private final StudioService studioService;

    /**
     * [Worker 상태 업데이트 메시지 핸들러]
     * Python Worker 측에서 상태가 변경될 때마다(진행중, 완료, 실패) 이 메서드가 호출됩니다.
     * * @param update Worker 로부터 수신한 상태 정보 DTO
     */
    @RabbitListener(queues = "${rabbitmq.status.queue.name}")
    public void handleWorkerStatusUpdate(WorkerJobStatusUpdate update) {
        // [QC] 필수 데이터 검증 (데이터 정합성 보장)
        if (update.getJobId() == null) {
            log.error("❌ [RabbitMQ] 수신된 메시지에 JobID가 누락되었습니다. 메시지 버림 처리. Payload: {}", update);
            return;
        }

        try {
            log.info("🐰 [RabbitMQ] 상태 업데이트 수신 - 작업 ID: {}, 현재상태: {}, 진행률: {}",
                    update.getJobId(),
                    update.getStatus(),
                    update.getProgressDetail() != null ? update.getProgressDetail() : "N/A");

            // 1. 서비스 레이어 요청 객체로 변환 (DTO 매핑 로직 분리 권장)
            // 실무에서는 별도의 Mapper 클래스나 DTO 내부의 toServiceRequest() 메서드를 활용하는 것이 깔끔합니다.
            StudioJobStatusUpdateRequest serviceRequest = StudioJobStatusUpdateRequest.builder()
                    .status(update.getStatus())
                    .progressDetail(update.getProgressDetail())
                    .resultVideoUrl(update.getResultVideoUrl())
                    .errorMessage(update.getErrorMessage())
                    .build();

            // 2. 비즈니스 로직 호출 (DB 상태 업데이트 및 도메인 이벤트 발행 트리거)
            studioService.updateStudioJobStatus(update.getJobId(), serviceRequest);

            log.info("✅ [RabbitMQ] 상태 업데이트 성공적으로 반영됨 - 작업 ID: {}", update.getJobId());

        } catch (Exception e) {
            // [중요] 상세 로그 기록: 예외 타입과 메시지를 포함하여 추적성 확보
            log.error("❌ [RabbitMQ] 상태 업데이트 처리 중 예외 발생 - 작업 ID: {}, 사유: {}",
                    update.getJobId(), e.getMessage(), e);

            /*
             * [현업 실무 포인트]
             * 여기서 예외를 던지는(throw) 이유는 RabbitMQ의 Acknowledgment(ACK) 메커니즘 때문입니다.
             * 예외가 던져져야 스프링 AMQP가 'nack' 을 보내고,
             * 설정된 정책에 따라 재시도하거나 최종적으로 DLQ(Dead Letter Queue)로 이동시킵니다.
             */
            throw e;
        }
    }
}
