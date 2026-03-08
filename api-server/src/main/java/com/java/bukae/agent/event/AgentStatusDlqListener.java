package com.java.bukae.agent.event;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.common.notification.SlackWebhookService;
import com.rabbitmq.client.Channel;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AgentStatusDlqListener {

    private final AgentService agentService;
    private final ObjectMapper objectMapper;
    private final SlackWebhookService slackWebhookService;

    @Value("${rabbitmq.agent.status.queue.name}")
    private String agentStatusQueueName;

    @Transactional
    @RabbitListener(queues = "${rabbitmq.agent.status.queue.name}.dlq")
    public void handleAgentStatusQueueFailure(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();

        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            String reason = extractFailureReason(message);
            String stage = extractTextField(message.getBody(), "stage");
            UUID jobId = extractUuidField(message.getBody(), "job_id");

            log.error("[DLQ-AGENT-STATUS] agent status 최종 실패. queue={}, reason={}, jobId={}, stage={}, payload={}",
                    agentStatusQueueName, reason, jobId, stage, payload);

            if (jobId != null) {
                agentService.markJobFailedFromDlq(
                        jobId,
                        "Agent status queue processing failed after retries: " + reason
                );
            }

            Map<String, String> context = Map.of(
                    "Queue", agentStatusQueueName,
                    "Reason", reason,
                    "Job ID", jobId != null ? jobId.toString() : "unknown",
                    "Stage", stage != null ? stage : "unknown"
            );
            slackWebhookService.sendCriticalAlert(
                    "Agent 상태 메시지 최종 실패",
                    payload.substring(0, Math.min(payload.length(), 200)),
                    context
            );

            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            log.error("[DLQ-AGENT-STATUS] DLQ 처리 중 치명적 예외 발생", e);
            channel.basicReject(deliveryTag, false);
        }
    }

    private String extractFailureReason(Message message) {
        Map<String, Object> headers = message.getMessageProperties().getHeaders();
        Object xDeath = headers.get("x-death");

        if (xDeath instanceof List<?> deathList && !deathList.isEmpty()) {
            Object firstEntry = deathList.get(0);
            if (firstEntry instanceof Map<?, ?> deathMap) {
                return String.valueOf(deathMap.get("reason"));
            }
        }

        return "unknown-reason";
    }

    private UUID extractUuidField(byte[] body, String fieldName) {
        String raw = extractTextField(body, fieldName);
        if (raw == null) {
            return null;
        }

        try {
            return UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            log.warn("[DLQ-AGENT-STATUS] UUID 파싱 실패. field={}, value={}", fieldName, raw);
            return null;
        }
    }

    private String extractTextField(byte[] body, String fieldName) {
        try {
            JsonNode root = objectMapper.readTree(body);
            return root.has(fieldName) ? root.get(fieldName).asText() : null;
        } catch (Exception e) {
            log.warn("[DLQ-AGENT-STATUS] 페이로드 JSON 파싱 실패", e);
            return null;
        }
    }
}
