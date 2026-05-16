package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(
        name = "project_workflow_outbox",
        indexes = {
                @Index(name = "idx_project_workflow_outbox_project_id", columnList = "project_id"),
                @Index(name = "idx_project_workflow_outbox_status_next_attempt", columnList = "status, next_attempt_at")
        },
        uniqueConstraints = {
                @UniqueConstraint(name = "uk_project_workflow_outbox_dedupe_key", columnNames = "dedupe_key")
        }
)
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProjectWorkflowOutbox extends BaseTimeEntity {

    @Id
    @Column(name = "outbox_id", nullable = false, columnDefinition = "uuid")
    private UUID outboxId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(name = "signal_type", nullable = false, length = 80)
    private ProjectWorkflowOutboxSignalType signalType;

    @Column(name = "dedupe_key", nullable = false, length = 160)
    private String dedupeKey;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payload;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private ProjectWorkflowOutboxStatus status;

    @Column(name = "attempt_count", nullable = false)
    private int attemptCount;

    @Column(name = "next_attempt_at", nullable = false)
    private LocalDateTime nextAttemptAt;

    @Column(name = "dispatched_at")
    private LocalDateTime dispatchedAt;

    @Column(name = "last_error", columnDefinition = "TEXT")
    private String lastError;

    public static ProjectWorkflowOutbox pending(
            UUID projectId,
            ProjectWorkflowOutboxSignalType signalType,
            String dedupeKey,
            Map<String, Object> payload
    ) {
        return ProjectWorkflowOutbox.builder()
                .outboxId(UUID.randomUUID())
                .projectId(projectId)
                .signalType(signalType)
                .dedupeKey(dedupeKey)
                .payload(payload)
                .status(ProjectWorkflowOutboxStatus.PENDING)
                .attemptCount(0)
                .nextAttemptAt(LocalDateTime.now())
                .build();
    }

    public boolean isDispatched() {
        return status == ProjectWorkflowOutboxStatus.DISPATCHED
                || status == ProjectWorkflowOutboxStatus.DEAD_LETTERED;
    }

    public boolean isDispatchable(LocalDateTime now) {
        if (status == ProjectWorkflowOutboxStatus.PENDING) {
            return true;
        }
        return status == ProjectWorkflowOutboxStatus.FAILED
                && (nextAttemptAt == null || !nextAttemptAt.isAfter(now));
    }

    public void markDispatching() {
        this.status = ProjectWorkflowOutboxStatus.DISPATCHING;
        this.attemptCount += 1;
        this.lastError = null;
    }

    public void markDispatched() {
        this.status = ProjectWorkflowOutboxStatus.DISPATCHED;
        this.dispatchedAt = LocalDateTime.now();
        this.lastError = null;
    }

    public void markFailed(String errorMessage, LocalDateTime nextAttemptAt) {
        this.status = ProjectWorkflowOutboxStatus.FAILED;
        this.lastError = errorMessage;
        this.nextAttemptAt = nextAttemptAt;
    }

    public void markLeaseExpired(LocalDateTime nextAttemptAt) {
        this.status = ProjectWorkflowOutboxStatus.FAILED;
        this.lastError = "dispatch lease expired";
        this.nextAttemptAt = nextAttemptAt;
    }

    public void markDeadLettered(String errorMessage) {
        this.status = ProjectWorkflowOutboxStatus.DEAD_LETTERED;
        this.lastError = errorMessage;
    }
}
