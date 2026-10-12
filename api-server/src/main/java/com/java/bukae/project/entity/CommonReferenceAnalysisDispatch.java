package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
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
@Table(name = "common_reference_analysis_dispatches", indexes = {
        @Index(name = "idx_common_reference_dispatch_due", columnList = "status, next_attempt_at"),
        @Index(name = "idx_common_reference_dispatch_lease", columnList = "status, lease_expires_at")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_common_reference_dispatch_analysis", columnNames = "common_analysis_id"),
        @UniqueConstraint(name = "uk_common_reference_dispatch_workflow", columnNames = "workflow_id"),
        @UniqueConstraint(name = "uk_common_reference_dispatch_user_idempotency", columnNames = {"user_id", "idempotency_key"})
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CommonReferenceAnalysisDispatch extends BaseTimeEntity {

    private static final long LEASE_SECONDS = 60L;
    private static final int MAX_ATTEMPTS = 10;

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "common_reference_analysis_dispatch_id", nullable = false, columnDefinition = "uuid")
    private UUID dispatchId;

    @Column(name = "common_analysis_id", nullable = false, unique = true, columnDefinition = "uuid")
    private UUID commonAnalysisId;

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
    private CommonReferenceAnalysisDispatchStatus status = CommonReferenceAnalysisDispatchStatus.PENDING;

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

    public static CommonReferenceAnalysisDispatch pending(
            UUID commonAnalysisId,
            UUID userId,
            String idempotencyKey,
            String requestHash,
            String workflowId,
            Map<String, Object> workflowInput
    ) {
        return CommonReferenceAnalysisDispatch.builder()
                .commonAnalysisId(commonAnalysisId)
                .userId(userId)
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .workflowId(workflowId)
                .workflowInput(workflowInput)
                .status(CommonReferenceAnalysisDispatchStatus.PENDING)
                .attemptCount(0)
                .nextAttemptAt(LocalDateTime.now())
                .build();
    }

    public boolean isLeaseExpired(LocalDateTime now) {
        return status == CommonReferenceAnalysisDispatchStatus.DISPATCHING
                && leaseExpiresAt != null && !leaseExpiresAt.isAfter(now);
    }

    public void markDispatching(LocalDateTime now) {
        status = CommonReferenceAnalysisDispatchStatus.DISPATCHING;
        attemptCount += 1;
        leaseExpiresAt = now.plusSeconds(LEASE_SECONDS);
        lastError = null;
    }

    public void markDispatched(String runId, LocalDateTime now) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("workflow run id is required");
        }
        if (lastRunId != null && !lastRunId.equals(runId)) {
            throw new IllegalStateException("workflow run identity cannot change");
        }
        status = CommonReferenceAnalysisDispatchStatus.DISPATCHED;
        lastRunId = runId;
        dispatchedAt = now;
        leaseExpiresAt = null;
        lastError = null;
    }

    /** Binds a callback's run identity while the dispatch claim is still in flight. */
    public void bindRunId(String runId) {
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("workflow run id is required");
        }
        if (lastRunId != null && !lastRunId.equals(runId)) {
            throw new IllegalStateException("workflow run identity cannot change");
        }
        lastRunId = runId;
    }

    public boolean markFailed(String error, LocalDateTime nextAttemptAt) {
        lastError = error;
        leaseExpiresAt = null;
        if (attemptCount >= MAX_ATTEMPTS) {
            status = CommonReferenceAnalysisDispatchStatus.DEAD_LETTERED;
            this.nextAttemptAt = nextAttemptAt;
            return true;
        }
        status = CommonReferenceAnalysisDispatchStatus.FAILED;
        this.nextAttemptAt = nextAttemptAt;
        return false;
    }

    public void markLeaseExpired(LocalDateTime now) {
        status = CommonReferenceAnalysisDispatchStatus.FAILED;
        nextAttemptAt = now;
        leaseExpiresAt = null;
        lastError = "dispatch lease expired";
    }
}
