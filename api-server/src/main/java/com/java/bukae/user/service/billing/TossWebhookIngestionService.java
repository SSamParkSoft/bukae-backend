package com.java.bukae.user.service.billing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.BillingWebhookEvent;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingWebhookEventRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.HexFormat;
import java.util.Set;
import java.util.UUID;

/** Durable, minimized Toss webhook intake. Provider payload never settles a payment. */
@Service
@RequiredArgsConstructor
public class TossWebhookIngestionService {
    static final String PROVIDER = "TOSS";
    static final Set<String> DOCUMENTED_EVENTS = Set.of("BILLING_DELETED", "PAYMENT_STATUS_CHANGED");
    private static final int MAX_PAYLOAD_BYTES = 32 * 1024;

    private final ObjectMapper objectMapper;
    private final BillingWebhookEventRepository eventRepository;
    private final BillingCheckoutSessionRepository checkoutSessionRepository;
    private final Clock applicationClock;

    @Transactional
    public IngestionResult ingest(JsonNode body, String transmissionId) {
        return ingest(body, transmissionId, null, null);
    }

    @Transactional
    public IngestionResult ingest(JsonNode body, String transmissionId, String transmissionTime,
                                  String retriedCount) {
        if (body == null || !body.isObject()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        if (serializedSize(body) > MAX_PAYLOAD_BYTES) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        JsonNode data = body.path("data");
        String eventType = firstText(body, "eventType", "type");
        if (eventType == null) eventType = firstText(data, "eventType", "type");
        eventType = bounded(eventType == null ? "UNSUPPORTED" : eventType, 100);
        String paymentKey = bounded(firstText(data, "paymentKey"), 200);
        String orderId = bounded(firstText(data, "orderId"), 64);
        String status = bounded(firstText(data, "status"), 50);
        String lastTransactionKey = bounded(firstText(data, "lastTransactionKey"), 200);
        if (lastTransactionKey == null) lastTransactionKey = bounded(firstText(body, "lastTransactionKey"), 200);
        String createdAt = firstText(body, "createdAt");
        if (createdAt == null) createdAt = firstText(data, "createdAt");
        createdAt = bounded(createdAt, 100);
        String billingKeyFingerprint = null;
        if ("BILLING_DELETED".equals(eventType)) {
            String billingKey = firstText(body, "billingKey");
            if (billingKey == null) billingKey = firstText(data, "billingKey");
            billingKeyFingerprint = billingKey == null ? null : sha256(billingKey);
        }

        String deduplicationKey = "BILLING_DELETED".equals(eventType)
                ? sha256(String.join("|", PROVIDER, eventType, nullToEmpty(createdAt),
                nullToEmpty(billingKeyFingerprint)))
                : sha256(String.join("|", PROVIDER, eventType, nullToEmpty(createdAt),
                nullToEmpty(paymentKey), nullToEmpty(orderId), nullToEmpty(status),
                nullToEmpty(lastTransactionKey)));
        eventRepository.lockDeduplicationKey(deduplicationKey);
        if (eventRepository.findByDeduplicationKeyForUpdate(deduplicationKey).isPresent()) {
            return new IngestionResult(deduplicationKey, true);
        }

        ObjectNode minimized = objectMapper.createObjectNode();
        putIfText(minimized, "eventType", eventType);
        putIfText(minimized, "paymentKey", paymentKey);
        putIfText(minimized, "orderId", orderId);
        putIfText(minimized, "status", status);
        putIfText(minimized, "createdAt", createdAt);
        putIfText(minimized, "lastTransactionKey", lastTransactionKey);
        putIfText(minimized, "billingKeyFingerprint", billingKeyFingerprint);
        putIfText(minimized, "transmissionId", bounded(transmissionId, 200));
        putIfText(minimized, "transmissionTime", bounded(transmissionTime, 100));
        putIfText(minimized, "transmissionRetriedCount", bounded(retriedCount, 20));
        LocalDateTime receivedAt = LocalDateTime.ofInstant(applicationClock.instant(),
                com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE);
        BillingWebhookEvent event = BillingWebhookEvent.builder()
                .billingWebhookEventId(UUID.randomUUID())
                .provider(PROVIDER)
                .deduplicationKey(deduplicationKey)
                .eventType(eventType)
                .providerPaymentKey(paymentKey)
                .providerOrderId(orderId)
                .providerStatus(status)
                .payload(minimized)
                .receivedAt(receivedAt)
                .processingStatus("RECEIVED")
                .build();
        eventRepository.save(event);
        return new IngestionResult(deduplicationKey, false);
    }

    @Transactional
    public EventClaim claimForProcessing(UUID eventId) {
        BillingWebhookEvent event = eventRepository.findByIdForUpdate(eventId).orElse(null);
        if (event == null || !"RECEIVED".equals(event.getProcessingStatus())) return null;
        event.markProcessing();
        return new EventClaim(event.getBillingWebhookEventId(), event.getEventType(),
                event.getProviderPaymentKey(), event.getProviderOrderId(), event.getProviderStatus(),
                event.getPayload());
    }

    @Transactional
    public void markProcessed(UUID eventId) {
        eventRepository.findByIdForUpdate(eventId).ifPresent(event -> {
            if ("PROCESSING".equals(event.getProcessingStatus())) event.markProcessed(now());
        });
    }

    @Transactional
    public void markFailed(UUID eventId, String reason) {
        eventRepository.findByIdForUpdate(eventId).ifPresent(event -> {
            if ("PROCESSING".equals(event.getProcessingStatus())) event.markFailed(reason);
        });
    }

    @Transactional
    public void markReviewRequired(UUID eventId, String reason) {
        eventRepository.findByIdForUpdate(eventId).ifPresent(event -> {
            if ("PROCESSING".equals(event.getProcessingStatus())) event.markReviewRequired(reason);
        });
    }

    @Transactional
    public void markSessionReviewRequired(UUID sessionId, String reason) {
        if (sessionId == null) return;
        checkoutSessionRepository.findByIdForUpdate(sessionId).ifPresent(session -> {
            if (session.getStatus() != com.java.bukae.user.entity.billing.BillingCheckoutStatus.PAID
                    && session.getStatus() != com.java.bukae.user.entity.billing.BillingCheckoutStatus.FAILED
                    && session.getStatus() != com.java.bukae.user.entity.billing.BillingCheckoutStatus.EXPIRED) {
                session.markReviewRequired(reason);
            }
        });
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(),
                com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE);
    }

    private int serializedSize(JsonNode body) {
        try {
            return objectMapper.writeValueAsBytes(body).length;
        } catch (JsonProcessingException exception) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }

    private static String firstText(JsonNode node, String... names) {
        if (node == null || node.isMissingNode() || node.isNull()) return null;
        for (String name : names) {
            JsonNode value = node.get(name);
            if (value != null && value.isTextual() && !value.asText().isBlank()) return value.asText();
        }
        return null;
    }

    private static void putIfText(ObjectNode node, String name, String value) {
        if (value != null && !value.isBlank()) node.put(name, value);
    }

    private static String nullToEmpty(String value) {
        return value == null ? "" : value;
    }

    private static String bounded(String value, int maxLength) {
        if (value == null || value.length() <= maxLength) return value;
        return value.substring(0, maxLength);
    }

    private static String sha256(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    public record IngestionResult(String deduplicationKey, boolean duplicate) { }

    public record EventClaim(UUID eventId, String eventType, String paymentKey, String orderId,
                             String providerStatus, JsonNode payload) { }
}
