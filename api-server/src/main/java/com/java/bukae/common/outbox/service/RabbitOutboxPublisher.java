package com.java.bukae.common.outbox.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.common.outbox.entity.OutboxEvent;
import com.java.bukae.common.outbox.entity.OutboxStatus;
import com.java.bukae.common.outbox.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RabbitOutboxPublisher {

    private static final TypeReference<Map<String, Object>> MAP_TYPE = new TypeReference<>() {
    };

    private final OutboxEventRepository outboxEventRepository;
    private final RabbitTemplate rabbitTemplate;
    private final ObjectMapper objectMapper;
    private final SlackWebhookService slackWebhookService;

    @Value("${app.outbox.publisher.batch-size:20}")
    private int batchSize;

    @Value("${app.outbox.publisher.max-attempts:5}")
    private int maxAttempts;

    @Value("${app.outbox.publisher.retry-delay-ms:10000}")
    private long retryDelayMs;

    @Scheduled(fixedDelayString = "${app.outbox.publisher.fixed-delay-ms:5000}")
    @Transactional
    public void publishPendingEvents() {
        publishNextBatch();
    }

    @Transactional
    public int publishNextBatch() {
        List<OutboxEvent> pendingEvents = outboxEventRepository.findPublishableEvents(
                OutboxStatus.PENDING,
                LocalDateTime.now(),
                PageRequest.of(0, batchSize));

        pendingEvents.forEach(this::publishSingleEvent);
        return pendingEvents.size();
    }

    private void publishSingleEvent(OutboxEvent event) {
        try {
            Object payload = objectMapper.readValue(event.getPayload(), Object.class);
            Map<String, Object> headers = objectMapper.readValue(event.getHeaders(), MAP_TYPE);

            rabbitTemplate.convertAndSend(event.getExchangeName(), event.getRoutingKey(), payload, message -> {
                applyHeaders(message.getMessageProperties(), headers);
                return message;
            });

            event.markPublished(LocalDateTime.now());
            log.info("📤 [OUTBOX] 메시지 발행 완료 - OutboxID: {}, Aggregate: {}:{}",
                    event.getId(), event.getAggregateType(), event.getAggregateId());
        } catch (Exception e) {
            handlePublishFailure(event, e);
        }
    }

    private void applyHeaders(org.springframework.amqp.core.MessageProperties properties, Map<String, Object> headers) {
        String contentType = stringValue(headers.get("contentType"), "application/json");
        String contentEncoding = stringValue(headers.get("contentEncoding"), "utf-8");

        properties.setContentType(contentType);
        properties.setContentEncoding(contentEncoding);

        headers.forEach((key, value) -> {
            if (!"contentType".equals(key) && !"contentEncoding".equals(key)) {
                properties.setHeader(key, value);
            }
        });
    }

    private void handlePublishFailure(OutboxEvent event, Exception e) {
        String errorMessage = buildErrorMessage(e);
        boolean exhausted = event.recordPublishFailure(
                errorMessage,
                LocalDateTime.now().plusNanos(retryDelayMs * 1_000_000L),
                maxAttempts);

        log.error("❌ [OUTBOX] 메시지 발행 실패 - OutboxID: {}, Attempt: {}, Error: {}",
                event.getId(), event.getAttemptCount(), errorMessage, e);

        if (exhausted) {
            slackWebhookService.sendCriticalAlert(
                    "Outbox 발행 최종 실패",
                    "RabbitMQ publish failed after max retries",
                    Map.of(
                            "Outbox ID", event.getId().toString(),
                            "Aggregate", event.getAggregateType() + ":" + event.getAggregateId(),
                            "Event Type", event.getEventType(),
                            "Exchange", event.getExchangeName(),
                            "Routing Key", event.getRoutingKey()));
        }
    }

    private String buildErrorMessage(Exception e) {
        String message = e.getMessage();
        if (message == null || message.isBlank()) {
            return e.getClass().getSimpleName();
        }
        return e.getClass().getSimpleName() + ": " + message;
    }

    private String stringValue(Object value, String defaultValue) {
        return value == null ? defaultValue : String.valueOf(value);
    }
}
