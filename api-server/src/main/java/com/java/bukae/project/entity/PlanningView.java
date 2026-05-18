package com.java.bukae.project.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "planning_views")
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class PlanningView {

    @Id
    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "planning_session_id", columnDefinition = "uuid")
    private UUID planningSessionId;

    @Column(name = "active_attempt_id", columnDefinition = "uuid")
    private UUID activeAttemptId;

    @Enumerated(EnumType.STRING)
    @Column(name = "planning_status", length = 50)
    private PlanningStatus planningStatus;

    @Column(name = "latest_summary", columnDefinition = "TEXT")
    private String latestSummary;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "candidate_angles", columnDefinition = "jsonb")
    private List<Map<String, Object>> candidateAngles;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "decision_cards", columnDefinition = "jsonb")
    private List<Map<String, Object>> decisionCards;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "clarifying_questions", columnDefinition = "jsonb")
    private List<Map<String, Object>> clarifyingQuestions;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "canonical_slot_state", columnDefinition = "jsonb")
    private Map<String, Object> canonicalSlotState;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "planning_artifacts", columnDefinition = "jsonb")
    private Map<String, Object> planningArtifacts;

    @Column(name = "failure_category", length = 100)
    private String failureCategory;

    @Column(name = "failure_summary", columnDefinition = "TEXT")
    private String failureSummary;

    @Column(name = "failure_retryable")
    private Boolean failureRetryable;

    @Column(name = "failure_suggested_action", columnDefinition = "TEXT")
    private String failureSuggestedAction;

    @Column(name = "failure_source", length = 100)
    private String failureSource;

    @Column(name = "failure_occurred_at")
    private LocalDateTime failureOccurredAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static PlanningView create(UUID projectId, UUID planningSessionId) {
        return PlanningView.builder()
                .projectId(projectId)
                .planningSessionId(planningSessionId)
                .build();
    }

    public void updateActiveAttempt(UUID activeAttemptId) {
        this.activeAttemptId = activeAttemptId;
    }

    public void update(
            UUID planningSessionId,
            PlanningStatus planningStatus,
            String latestSummary,
            List<Map<String, Object>> candidateAngles,
            List<Map<String, Object>> decisionCards,
            List<Map<String, Object>> clarifyingQuestions,
            Map<String, Object> canonicalSlotState,
            Map<String, Object> planningArtifacts
    ) {
        this.planningSessionId = planningSessionId;
        this.planningStatus = planningStatus;
        this.latestSummary = latestSummary;
        this.candidateAngles = candidateAngles;
        this.decisionCards = decisionCards;
        this.clarifyingQuestions = clarifyingQuestions;
        this.canonicalSlotState = canonicalSlotState;
        this.planningArtifacts = planningArtifacts;
        clearFailure();
    }

    public void updateFailure(
            UUID planningSessionId,
            PlanningStatus planningStatus,
            String latestSummary,
            String failureCategory,
            String failureSummary,
            Boolean failureRetryable,
            String failureSuggestedAction,
            String failureSource,
            LocalDateTime failureOccurredAt
    ) {
        this.planningSessionId = planningSessionId;
        this.planningStatus = planningStatus;
        this.latestSummary = latestSummary;
        this.failureCategory = failureCategory;
        this.failureSummary = failureSummary;
        this.failureRetryable = failureRetryable;
        this.failureSuggestedAction = failureSuggestedAction;
        this.failureSource = failureSource;
        this.failureOccurredAt = failureOccurredAt;
    }

    public void clearFailure() {
        this.failureCategory = null;
        this.failureSummary = null;
        this.failureRetryable = null;
        this.failureSuggestedAction = null;
        this.failureSource = null;
        this.failureOccurredAt = null;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
