package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "agent_runs", indexes = {
        @Index(name = "idx_agent_runs_job_id", columnList = "jobId"),
        @Index(name = "idx_agent_runs_status_lease_until", columnList = "status, leaseUntil")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentRun extends BaseTimeEntity {

    public static final String STATUS_RUNNING = "RUNNING";
    public static final String STATUS_PAUSED_USER_INPUT = "PAUSED_USER_INPUT";
    public static final String STATUS_RECOVERY_REQUESTED = "RECOVERY_REQUESTED";
    public static final String STATUS_FAILED = "FAILED";
    public static final String STATUS_COMPLETED = "COMPLETED";

    @Id
    @Column(columnDefinition = "uuid")
    private UUID runId;

    @Column(nullable = false, columnDefinition = "uuid")
    private UUID jobId;

    @Column(nullable = false)
    @Builder.Default
    private long stateVersion = 0L;

    @Column(nullable = false)
    @Builder.Default
    private long activeCommandVersion = 0L;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String workflowVersion = "v1";

    @Column(length = 100)
    private String promptBundleVersion;

    @Column(length = 100)
    private String modelRouteVersion;

    @Column(length = 50)
    private String planningMode;

    @Column(nullable = false, length = 50)
    @Builder.Default
    private String status = "RUNNING";

    private LocalDateTime startedAt;

    private LocalDateTime endedAt;

    @Column(length = 50)
    private String terminalStatus;

    private LocalDateTime lastHeartbeatAt;

    private LocalDateTime leaseUntil;

    @Column(length = 100)
    private String lastCheckpointStage;

    @Column(nullable = false)
    @Builder.Default
    private int recoveryAttempts = 0;

    public static AgentRun initialize(UUID runId, UUID jobId) {
        return AgentRun.builder()
                .runId(runId)
                .jobId(jobId)
                .startedAt(LocalDateTime.now())
                .status(STATUS_RUNNING)
                .build();
    }

    public void applyControlEvent(
            String eventType,
            Long commandVersion,
            Long stateVersion,
            String workflowVersion,
            String promptBundleVersion,
            String modelRouteVersion,
            String planningMode,
            String lastCheckpointStage,
            Integer leaseTtlSeconds,
            String terminalStatusHint
    ) {
        LocalDateTime now = LocalDateTime.now();
        if (commandVersion != null) {
            this.activeCommandVersion = Math.max(this.activeCommandVersion, commandVersion);
        }
        if (stateVersion != null) {
            this.stateVersion = Math.max(this.stateVersion, stateVersion);
        }
        if (workflowVersion != null && !workflowVersion.isBlank()) {
            this.workflowVersion = workflowVersion;
        }
        if (promptBundleVersion != null && !promptBundleVersion.isBlank()) {
            this.promptBundleVersion = promptBundleVersion;
        }
        if (modelRouteVersion != null && !modelRouteVersion.isBlank()) {
            this.modelRouteVersion = modelRouteVersion;
        }
        if (planningMode != null && !planningMode.isBlank()) {
            this.planningMode = planningMode;
        }
        if (lastCheckpointStage != null && !lastCheckpointStage.isBlank()) {
            this.lastCheckpointStage = lastCheckpointStage;
        }

        if (this.startedAt == null || "RUN_STARTED".equalsIgnoreCase(eventType)) {
            this.startedAt = now;
        }

        if ("HEARTBEAT".equalsIgnoreCase(eventType)) {
            this.lastHeartbeatAt = now;
        }

        if (leaseTtlSeconds != null && leaseTtlSeconds > 0) {
            this.leaseUntil = now.plusSeconds(leaseTtlSeconds);
            if (this.lastHeartbeatAt == null) {
                this.lastHeartbeatAt = now;
            }
        }

        if (terminalStatusHint != null && !terminalStatusHint.isBlank()) {
            this.terminalStatus = terminalStatusHint;
        }

        switch (eventType == null ? "" : eventType.toUpperCase()) {
            case "RUN_STARTED", "HEARTBEAT", "CHECKPOINT", "NODE_STARTED", "NODE_COMPLETED" -> this.status = STATUS_RUNNING;
            case "HUMAN_APPROVAL_REQUIRED" -> this.status = STATUS_PAUSED_USER_INPUT;
            case "NODE_FAILED" -> {
                this.status = STATUS_FAILED;
                if (this.terminalStatus == null) {
                    this.terminalStatus = STATUS_FAILED;
                }
                this.endedAt = now;
            }
            case "RUN_RELEASED" -> {
                if ("FAILED".equalsIgnoreCase(this.terminalStatus)) {
                    this.status = STATUS_FAILED;
                } else if ("COMPLETED".equalsIgnoreCase(this.terminalStatus)) {
                    this.status = STATUS_COMPLETED;
                } else {
                    this.status = "RELEASED";
                }
                this.endedAt = now;
            }
            default -> {
            }
        }
    }

    public void markRecoveryRequested() {
        this.recoveryAttempts += 1;
        this.status = STATUS_RECOVERY_REQUESTED;
    }

    public void markRecoveryRequested(long commandVersion, int leaseTtlSeconds) {
        this.recoveryAttempts += 1;
        this.activeCommandVersion = Math.max(this.activeCommandVersion, commandVersion);
        this.status = STATUS_RECOVERY_REQUESTED;
        this.lastHeartbeatAt = LocalDateTime.now();
        this.leaseUntil = this.lastHeartbeatAt.plusSeconds(Math.max(1, leaseTtlSeconds));
    }

    public void deferLease(int leaseTtlSeconds) {
        LocalDateTime now = LocalDateTime.now();
        this.lastHeartbeatAt = now;
        this.leaseUntil = now.plusSeconds(Math.max(1, leaseTtlSeconds));
    }

    public void resumeFromUserAnswer(long commandVersion, long stateVersion, String workflowVersion, int leaseTtlSeconds) {
        LocalDateTime now = LocalDateTime.now();
        this.activeCommandVersion = Math.max(this.activeCommandVersion, commandVersion);
        this.stateVersion = Math.max(this.stateVersion, stateVersion);
        if (workflowVersion != null && !workflowVersion.isBlank()) {
            this.workflowVersion = workflowVersion;
        }
        if (this.startedAt == null) {
            this.startedAt = now;
        }
        this.status = STATUS_RUNNING;
        this.lastHeartbeatAt = now;
        this.leaseUntil = now.plusSeconds(Math.max(1, leaseTtlSeconds));
    }

    public void markRecoveryExhausted() {
        this.status = STATUS_FAILED;
        this.terminalStatus = STATUS_FAILED;
        this.endedAt = LocalDateTime.now();
    }
}
