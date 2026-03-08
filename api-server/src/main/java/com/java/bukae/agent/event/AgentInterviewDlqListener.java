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
public class AgentInterviewDlqListener {

    private final AgentService agentService;
    private final ObjectMapper objectMapper;
    private final SlackWebhookService slackWebhookService;

    @Value("${rabbitmq.agent.interview.queue.name}")
    private String agentInterviewQueueName;

    @Transactional
    @RabbitListener(queues = "${rabbitmq.agent.interview.queue.name}.dlq")
    public void handleAgentInterviewQueueFailure(Message message, Channel channel) throws IOException {
        long deliveryTag = message.getMessageProperties().getDeliveryTag();

        try {
            String payload = new String(message.getBody(), StandardCharsets.UTF_8);
            String reason = extractFailureReason(message);
            UUID jobId = extractUuidField(message.getBody(), "job_id");

            log.error("[DLQ-AGENT-INTERVIEW] interview message 최종 실패. queue={}, reason={}, jobId={}, payload={}",
                    agentInterviewQueueName, reason, jobId, payload);

            if (jobId != null) {
                agentService.markJobFailedFromDlq(
                        jobId,
                        "Agent interview queue processing failed after retries: " + reason
                );
            }

            Map<String, String> context = Map.of(
                    "Queue", agentInterviewQueueName,
                    "Reason", reason,
                    "Job ID", jobId != null ? jobId.toString() : "unknown"
            );
            slackWebhookService.sendCriticalAlert(
                    "Agent 인터뷰 메시지 최종 실패",
                    payload.substring(0, Math.min(payload.length(), 200)),
                    context
            );

            channel.basicAck(deliveryTag, false);
        } catch (Exception e) {
            log.error("[DLQ-AGENT-INTERVIEW] DLQ 처리 중 치명적 예외 발생", e);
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
        try {
            JsonNode root = objectMapper.readTree(body);
            if (!root.has(fieldName)) {
                return null;
            }
            return UUID.fromString(root.get(fieldName).asText());
        } catch (Exception e) {
            log.warn("[DLQ-AGENT-INTERVIEW] job_id 파싱 실패", e);
            return null;
        }
    }
}
