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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "reference_guide_generation_operations", indexes = {
        @Index(name = "idx_reference_guide_generation_reference_analysis", columnList = "user_id, reference_analysis_id, created_at"),
        @Index(name = "idx_reference_guide_generation_request", columnList = "generation_request_id"),
        @Index(name = "idx_reference_guide_generation_recovery", columnList = "workflow_started_at, reference_guide_generation_operation_id")
}, uniqueConstraints = {
        @UniqueConstraint(name = "uk_reference_guide_generation_user_idempotency", columnNames = {"user_id", "idempotency_key"})
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceGuideGenerationOperation extends BaseTimeEntity {

    @Id
    @Column(name = "reference_guide_generation_operation_id", nullable = false, columnDefinition = "uuid")
    private UUID operationId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "reference_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID referenceAnalysisId;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Column(name = "request_hash", nullable = false, length = 64)
    private String requestHash;

    @Column(name = "output_profile", nullable = false, length = 80)
    private String outputProfile;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "brief_version_id", nullable = false, columnDefinition = "uuid")
    private UUID briefVersionId;

    @Column(name = "start_project_outbox_id", nullable = false, columnDefinition = "uuid")
    private UUID startProjectOutboxId;

    @Column(name = "workflow_run_id", length = 200)
    private String workflowRunId;

    @Column(name = "workflow_started_at")
    private LocalDateTime workflowStartedAt;

    @Column(name = "generation_request_id", columnDefinition = "uuid")
    private UUID generationRequestId;

    @Column(name = "credit_event_id", columnDefinition = "uuid")
    private UUID creditEventId;

    @Column(name = "request_generation_outbox_id", columnDefinition = "uuid")
    private UUID requestGenerationOutboxId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 40)
    private ReferenceGuideGenerationOperationStatus status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "response_payload", columnDefinition = "jsonb")
    private Map<String, Object> responsePayload;

    public static ReferenceGuideGenerationOperation admissionPending(
            UUID userId,
            UUID referenceAnalysisId,
            String idempotencyKey,
            String requestHash,
            String outputProfile,
            UUID projectId,
            UUID briefVersionId,
            UUID startProjectOutboxId
    ) {
        return builder()
                .operationId(UUID.randomUUID())
                .userId(userId)
                .referenceAnalysisId(referenceAnalysisId)
                .idempotencyKey(idempotencyKey)
                .requestHash(requestHash)
                .outputProfile(outputProfile)
                .projectId(projectId)
                .briefVersionId(briefVersionId)
                .startProjectOutboxId(startProjectOutboxId)
                .status(ReferenceGuideGenerationOperationStatus.ADMISSION_PENDING)
                .responsePayload(new LinkedHashMap<>())
                .build();
    }

    public void markWorkflowStarted(String workflowRunId, LocalDateTime startedAt) {
        if (workflowRunId == null || workflowRunId.isBlank() || startedAt == null) {
            throw new IllegalArgumentException("workflow run과 시작 시각이 필요합니다.");
        }
        if (status == ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED
                || status == ReferenceGuideGenerationOperationStatus.COMPLETED
                || status == ReferenceGuideGenerationOperationStatus.FAILED
                || status == ReferenceGuideGenerationOperationStatus.CANCELLED
                || status == ReferenceGuideGenerationOperationStatus.EXPIRED) {
            return;
        }
        this.workflowRunId = workflowRunId;
        this.workflowStartedAt = startedAt;
        this.status = ReferenceGuideGenerationOperationStatus.WORKFLOW_STARTED;
    }

    public void markGenerationEnqueued(UUID generationRequestId, UUID creditEventId, UUID outboxId) {
        if (generationRequestId == null || creditEventId == null || outboxId == null) {
            throw new IllegalArgumentException("generation, credit, outbox linkage가 필요합니다.");
        }
        this.generationRequestId = generationRequestId;
        this.creditEventId = creditEventId;
        this.requestGenerationOutboxId = outboxId;
        this.status = ReferenceGuideGenerationOperationStatus.GENERATION_ENQUEUED;
    }

    public void markStartRecoveryRequired() {
        if (workflowRunId == null || workflowStartedAt == null
                || generationRequestId != null || creditEventId != null || requestGenerationOutboxId != null) {
            throw new IllegalStateException("start recovery invariant가 유효하지 않습니다.");
        }
        this.status = ReferenceGuideGenerationOperationStatus.START_RECOVERY_REQUIRED;
    }

    public void recordResponse(Map<String, Object> responsePayload) {
        this.responsePayload = responsePayload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(responsePayload);
    }

    public void markTerminal(ReferenceGuideGenerationOperationStatus terminalStatus) {
        if (terminalStatus != ReferenceGuideGenerationOperationStatus.COMPLETED
                && terminalStatus != ReferenceGuideGenerationOperationStatus.FAILED
                && terminalStatus != ReferenceGuideGenerationOperationStatus.CANCELLED
                && terminalStatus != ReferenceGuideGenerationOperationStatus.EXPIRED) {
            throw new IllegalArgumentException("terminal operation status가 아닙니다.");
        }
        this.status = terminalStatus;
    }
}
