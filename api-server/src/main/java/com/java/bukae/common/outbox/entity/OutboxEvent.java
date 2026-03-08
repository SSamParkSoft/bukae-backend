package com.java.bukae.common.outbox.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "outbox_events", indexes = {
        @Index(name = "idx_outbox_events_status_available_at", columnList = "status, availableAt"),
        @Index(name = "idx_outbox_events_aggregate_id", columnList = "aggregateId")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class OutboxEvent extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(columnDefinition = "uuid")
    private UUID id;

    @Column(nullable = false, length = 100)
    private String aggregateType;

    @Column(nullable = false, length = 100)
    private String aggregateId;

    @Column(nullable = false, length = 100)
    private String eventType;

    @Column(nullable = false, length = 255)
    private String exchangeName;

    @Column(nullable = false, length = 255)
    private String routingKey;

    @Lob
    @Column(nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Lob
    @Column(nullable = false, columnDefinition = "TEXT")
    private String headers;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    @Builder.Default
    private OutboxStatus status = OutboxStatus.PENDING;

    @Column(nullable = false)
    @Builder.Default
    private int attemptCount = 0;

    @Column(nullable = false)
    private LocalDateTime availableAt;

    @Lob
    @Column(columnDefinition = "TEXT")
    private String lastError;

    @Column
    private LocalDateTime publishedAt;

    public static OutboxEvent pending(
            String aggregateType,
            String aggregateId,
            String eventType,
            String exchangeName,
            String routingKey,
            String payload,
            String headers,
            LocalDateTime availableAt) {
        return OutboxEvent.builder()
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .eventType(eventType)
                .exchangeName(exchangeName)
                .routingKey(routingKey)
                .payload(payload)
                .headers(headers)
                .status(OutboxStatus.PENDING)
                .attemptCount(0)
                .availableAt(availableAt)
                .build();
    }

    public void markPublished(LocalDateTime now) {
        this.status = OutboxStatus.PUBLISHED;
        this.publishedAt = now;
        this.lastError = null;
    }

    public boolean recordPublishFailure(String errorMessage, LocalDateTime nextAvailableAt, int maxAttempts) {
        this.attemptCount += 1;
        this.lastError = errorMessage;

        if (this.attemptCount >= maxAttempts) {
            this.status = OutboxStatus.FAILED;
            return true;
        }

        this.status = OutboxStatus.PENDING;
        this.availableAt = nextAvailableAt;
        return false;
    }
}
