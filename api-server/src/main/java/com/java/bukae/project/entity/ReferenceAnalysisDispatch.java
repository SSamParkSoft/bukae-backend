package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@DynamicUpdate
@Access(AccessType.FIELD)
@Table(
        name = "reference_analysis_dispatches",
        indexes = {
                @Index(name = "idx_reference_analysis_dispatch_due", columnList = "status, next_attempt_at"),
                @Index(name = "idx_reference_analysis_dispatch_lease", columnList = "status, lease_expires_at")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_reference_analysis_dispatch_reference", columnNames = "reference_analysis_id"),
                @UniqueConstraint(name = "uk_reference_analysis_dispatch_workflow", columnNames = "workflow_id"),
                @UniqueConstraint(name = "uk_reference_analysis_dispatch_user_idempotency", columnNames = {"user_id", "idempotency_key"})
        }
)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceAnalysisDispatch extends BaseTimeEntity {

    private static final long LEASE_SECONDS = 60L;
    private static final int MAX_ATTEMPTS = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "reference_analysis_dispatch_id", nullable = false, columnDefinition = "uuid")
    private UUID dispatchId;

    @Column(name = "reference_analysis_id", nullable = false, unique = true, columnDefinition = "uuid")
    private UUID referenceAnalysisId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "workflow_id", nullable = false, length = 200, unique = true)
    private String workflowId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "workflow_input", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> workflowInput;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    @Builder.Default
    private ReferenceAnalysisDispatchStatus status = ReferenceAnalysisDispatchStatus.PENDING;

    @Column(name = "attempt_count", nullable = false)
    @Builder.Default
    private int attemptCount = 0;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    @Column(name = "lease_expires_at")
    private LocalDateTime leaseExpiresAt;

    @Column(name = "last_run_id", length = 100)
    private String lastRunId;

    @Column(name = "dispatched_at")
    private LocalDateTime dispatchedAt;

    @Column(name = "last_error", columnDefinition = "text")
    private String lastError;

    public static ReferenceAnalysisDispatch pending(
            UUID referenceAnalysisId,
            UUID userId,
            String idempotencyKey,
            String requestHash,
            String workflowId,
            Map<String, Object> workflowInput
    ) {
        return ReferenceAnalysisDispatch.builder()
                .referenceAnalysisId(referenceAnalysisId)
                .userId(userId)
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .workflowId(workflowId)
                .workflowInput(workflowInput)
                .status(ReferenceAnalysisDispatchStatus.PENDING)
                .attemptCount(0)
                .nextAttemptAt(LocalDateTime.now())
                .build();
    }

    public boolean isDispatchable(LocalDateTime now) {
        if (status == ReferenceAnalysisDispatchStatus.PENDING) {
            return true;
        }
        return status == ReferenceAnalysisDispatchStatus.FAILED
                && nextAttemptAt != null
                && !nextAttemptAt.isAfter(now);
    }

    public boolean isLeaseExpired(LocalDateTime now) {
        return status == ReferenceAnalysisDispatchStatus.DISPATCHING
                && leaseExpiresAt != null
                && !leaseExpiresAt.isAfter(now);
    }

    public void markDispatching(LocalDateTime now) {
        this.status = ReferenceAnalysisDispatchStatus.DISPATCHING;
        this.attemptCount += 1;
        this.leaseExpiresAt = now.plusSeconds(LEASE_SECONDS);
        this.lastError = null;
    }

    public void markDispatched(String runId, LocalDateTime now) {
        this.status = ReferenceAnalysisDispatchStatus.DISPATCHED;
        this.lastRunId = runId;
        this.dispatchedAt = now;
        this.leaseExpiresAt = null;
        this.lastError = null;
    }

    public boolean markFailed(String error, LocalDateTime nextAttemptAt) {
        this.lastError = error;
        this.leaseExpiresAt = null;
        if (attemptCount >= MAX_ATTEMPTS) {
            this.status = ReferenceAnalysisDispatchStatus.DEAD_LETTERED;
            this.nextAttemptAt = nextAttemptAt;
            return true;
        }
        this.status = ReferenceAnalysisDispatchStatus.FAILED;
        this.nextAttemptAt = nextAttemptAt;
        return false;
    }

    public void markLeaseExpired(LocalDateTime now) {
        this.status = ReferenceAnalysisDispatchStatus.FAILED;
        this.nextAttemptAt = now;
        this.leaseExpiresAt = null;
        this.lastError = "dispatch lease expired";
    }

    public void markExpired(String error, LocalDateTime now) {
        this.status = ReferenceAnalysisDispatchStatus.EXPIRED;
        this.lastError = error;
        this.leaseExpiresAt = null;
        this.nextAttemptAt = now;
    }
}
