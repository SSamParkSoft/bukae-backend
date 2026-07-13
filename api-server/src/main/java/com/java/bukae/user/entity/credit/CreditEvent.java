package com.java.bukae.user.entity.credit;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityListeners;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.NonNull;
import org.hibernate.annotations.Check;
import org.springframework.data.annotation.CreatedDate;
import org.springframework.data.jpa.domain.support.AuditingEntityListener;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
@Table(name = "credit_events",
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_credit_events_idempotency_key", columnNames = "idempotency_key")
        },
        indexes = {
                @Index(name = "idx_credit_events_user_created", columnList = "user_id, created_at")
        })
@Check(constraints = "amount <> 0 and balance_snapshot >= 0")
@EntityListeners(AuditingEntityListener.class)
public class CreditEvent {

    @Id
    @Column(name = "event_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID eventId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    @NonNull
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(name = "event_type", nullable = false, length = 30)
    @NonNull
    private CreditEventType eventType;

    @Column(name = "amount", nullable = false)
    @NonNull
    private Long amount;

    @Column(name = "balance_snapshot", nullable = false)
    @NonNull
    private Long balanceSnapshot;

    @Column(name = "idempotency_key", nullable = false, length = 180)
    @NonNull
    private String idempotencyKey;

    @Column(name = "reference_id", columnDefinition = "uuid")
    private UUID referenceId;

    @Column(name = "description", nullable = false, length = 255)
    @NonNull
    private String description;

    @CreatedDate
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;
}
