package com.java.bukae.user.entity.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import jakarta.persistence.Version;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "billing_webhook_events",
        uniqueConstraints = @UniqueConstraint(
                name = "uk_billing_webhook_events_deduplication_key",
                columnNames = "deduplication_key"),
        indexes = {
                @Index(name = "idx_billing_webhook_events_order_status",
                        columnList = "provider_order_id, provider_status")
        })
public class BillingWebhookEvent extends BaseTimeEntity {

    @Id
    @Column(name = "billing_webhook_event_id", nullable = false, columnDefinition = "uuid")
    private UUID billingWebhookEventId;

    @Column(name = "provider", nullable = false, length = 30)
    private String provider;

    @Column(name = "deduplication_key", nullable = false, length = 200)
    private String deduplicationKey;

    @Column(name = "event_type", nullable = false, length = 100)
    private String eventType;

    @Column(name = "provider_payment_key", length = 200)
    private String providerPaymentKey;

    @Column(name = "provider_order_id", length = 64)
    private String providerOrderId;

    @Column(name = "provider_status", length = 50)
    private String providerStatus;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload", nullable = false, columnDefinition = "jsonb")
    private JsonNode payload;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "processed_at")
    private LocalDateTime processedAt;

    @Column(name = "processing_status", nullable = false, length = 30)
    private String processingStatus;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    public void markProcessed(LocalDateTime at) {
        processingStatus = "PROCESSED";
        processedAt = at;
        failureReason = null;
    }

    public void markProcessing() {
        if (!"RECEIVED".equals(processingStatus)) return;
        processingStatus = "PROCESSING";
    }

    public void markReviewRequired(String reason) {
        processingStatus = "REVIEW_REQUIRED";
        failureReason = reason == null || reason.isBlank() ? "WEBHOOK_RECONCILIATION_REQUIRED" : reason;
    }

    public void markFailed(String reason) {
        processingStatus = "FAILED";
        failureReason = reason == null || reason.isBlank() ? "WEBHOOK_PROCESSING_FAILED" : reason;
    }
}
