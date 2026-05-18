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
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "planning_sessions", indexes = {
        @Index(name = "idx_planning_sessions_project_id", columnList = "project_id"),
        @Index(name = "idx_planning_sessions_status", columnList = "status")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PlanningSession extends BaseTimeEntity {

    @Id
    @Column(name = "planning_session_id", nullable = false, columnDefinition = "uuid")
    private UUID planningSessionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private PlanningStatus status;

    @Column(name = "planning_mode", length = 50)
    private String planningMode;

    @Column(name = "agent_state_ref", length = 200)
    private String agentStateRef;

    @Column(name = "active_attempt_id", columnDefinition = "uuid")
    private UUID activeAttemptId;

    @Column(name = "latest_summary", columnDefinition = "TEXT")
    private String latestSummary;

    @Column(name = "turn_count", nullable = false)
    private Integer turnCount;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    public static PlanningSession create(UUID projectId, String planningMode) {
        return PlanningSession.builder()
                .planningSessionId(UUID.randomUUID())
                .projectId(projectId)
                .status(PlanningStatus.WAITING_FOR_USER)
                .planningMode(planningMode)
                .activeAttemptId(UUID.randomUUID())
                .turnCount(0)
                .startedAt(LocalDateTime.now())
                .build();
    }

    public void startAttempt(UUID attemptId, PlanningStatus status, String planningMode, String latestSummary) {
        this.activeAttemptId = attemptId != null ? attemptId : UUID.randomUUID();
        this.status = status;
        this.planningMode = planningMode;
        this.latestSummary = latestSummary;
        this.completedAt = null;
    }

    public void updateStatus(PlanningStatus status) {
        this.status = status;
        if (status == PlanningStatus.READY_FOR_APPROVAL || status == PlanningStatus.APPROVED
                || status == PlanningStatus.CANCELLED || status == PlanningStatus.FAILED) {
            this.completedAt = LocalDateTime.now();
        } else {
            this.completedAt = null;
        }
    }

    public void updateSummary(String latestSummary) {
        this.latestSummary = latestSummary;
    }

    public void updatePlanningMode(String planningMode) {
        this.planningMode = planningMode;
    }

    public void incrementTurnCount() {
        this.turnCount = (this.turnCount == null ? 0 : this.turnCount) + 1;
    }
}
