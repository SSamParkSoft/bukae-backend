package com.java.bukae.agent.event;

import com.java.bukae.agent.dto.message.AgentInterviewMessage;
import com.java.bukae.agent.dto.message.AgentSourceCommandMessage;
import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.service.AgentWorkflowStateService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentMqEventListener {

    private final RabbitTemplate rabbitTemplate;
    private final AgentWorkflowStateService agentWorkflowStateService;

    @Value("${rabbitmq.exchange.name}")
    private String exchangeName;

    @Value("${rabbitmq.agent.source.routing.key}")
    private String sourceRoutingKey;

    @Value("${rabbitmq.agent.interview.routing.key}")
    private String agentInterviewRoutingKey;

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleAgentJobCreated(AgentJobCreatedEvent event) {
        AgentJob job = event.job();

        try {
            AgentWorkflowState workflowState = agentWorkflowStateService.getByJobId(job.getId());
            Map<String, Object> stateSnapshot = new HashMap<>(workflowState.getSnapshotData());

            AgentSourceCommandMessage payload = AgentSourceCommandMessage.builder()
                    .message_id(UUID.randomUUID().toString())
                    .job_id(job.getId())
                    .user_id(job.getUserId())
                    .state_version(workflowState.getStateVersion())
                    .command_version(workflowState.getActiveCommandVersion())
                    .workflow_version(workflowState.getWorkflowVersion())
                    .video_url(job.getVideoUrl())
                    .product_info_url(job.getProductInfoUrl())
                    .product_info_text(job.getProductInfoText())
                    .product_image_urls(job.getProductImageUrls())
                    .state_snapshot(stateSnapshot)
                    .build();

            rabbitTemplate.convertAndSend(exchangeName, sourceRoutingKey, payload);
            log.info("[AgentMqEventListener] 소싱 메시지 RabbitMQ 발행 완료 (RoutingKey: {})", sourceRoutingKey);
        } catch (Exception e) {
            log.error("[AgentMqEventListener] 소싱 메시지 발행 실패. jobId={}", job.getId(), e);
            throw e;
        }
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void handleInterviewAnswerSubmitted(AgentInterviewAnswerSubmittedEvent event) {
        try {
            AgentInterviewMessage message = AgentInterviewMessage.builder()
                    .message_id(UUID.randomUUID().toString())
                    .job_id(event.jobId())
                    .state_version(event.stateVersion())
                    .command_version(event.commandVersion())
                    .workflow_version(event.workflowVersion())
                    .trigger_type(event.triggerType())
                    .answer(event.answer())
                    .state_snapshot(event.stateSnapshot())
                    .build();

            rabbitTemplate.convertAndSend(exchangeName, agentInterviewRoutingKey, message);
            log.info("[AgentMqEventListener] 인터뷰 메시지 RabbitMQ 발행 완료. jobId={}", event.jobId());
        } catch (Exception e) {
            log.error("[AgentMqEventListener] 인터뷰 메시지 발행 실패. jobId={}", event.jobId(), e);
            throw e;
        }
    }
}
