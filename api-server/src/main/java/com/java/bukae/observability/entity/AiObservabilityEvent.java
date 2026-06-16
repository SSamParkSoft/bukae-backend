package com.java.bukae.observability.entity;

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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "ai_observability_events", indexes = {
        @Index(name = "idx_ai_events_project_time", columnList = "project_id, occurred_at"),
        @Index(name = "idx_ai_events_prompt_time", columnList = "prompt_name, occurred_at"),
        @Index(name = "idx_ai_events_model_time", columnList = "model_name, occurred_at"),
        @Index(name = "idx_ai_events_failure_time", columnList = "failure_category, occurred_at"),
        @Index(name = "idx_ai_events_stage_time", columnList = "stage, occurred_at"),
        @Index(name = "idx_ai_events_idempotency_key", columnList = "idempotency_key", unique = true)
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AiObservabilityEvent {

    @Id
    @Column(name = "ai_event_id", nullable = false, columnDefinition = "uuid")
    private UUID aiEventId;

    @Column(name = "idempotency_key", nullable = false, length = 220, unique = true)
    private String idempotencyKey;

    @Column(name = "event_name", nullable = false, length = 120)
    private String eventName;

    @Column(name = "event_version", nullable = false)
    private Integer eventVersion;

    @Column(name = "occurred_at", nullable = false)
    private LocalDateTime occurredAt;

    @Column(name = "received_at", nullable = false)
    private LocalDateTime receivedAt;

    @Column(name = "project_id", columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "user_id", columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "workflow_id", length = 160)
    private String workflowId;

    @Column(name = "workflow_run_id", length = 160)
    private String workflowRunId;

    @Column(name = "activity_name", length = 120)
    private String activityName;

    @Column(name = "activity_attempt")
    private Integer activityAttempt;

    @Column(length = 80)
    private String stage;

    @Column(name = "prompt_name", length = 160)
    private String promptName;

    @Column(name = "prompt_version", length = 100)
    private String promptVersion;

    @Column(name = "model_name", length = 120)
    private String modelName;

    @Column(name = "model_route", length = 60)
    private String modelRoute;

    @Column(name = "input_tokens")
    private Integer inputTokens;

    @Column(name = "output_tokens")
    private Integer outputTokens;

    @Column(name = "cached_tokens")
    private Integer cachedTokens;

    @Column(name = "thoughts_tokens")
    private Integer thoughtsTokens;

    @Column(name = "total_tokens")
    private Integer totalTokens;

    @Column(name = "billable_input_tokens")
    private Integer billableInputTokens;

    @Column(name = "billable_output_tokens")
    private Integer billableOutputTokens;

    @Column(name = "estimated_cost_usd", precision = 14, scale = 8)
    private BigDecimal estimatedCostUsd;

    @Column(name = "latency_ms")
    private Long latencyMs;

    @Column(name = "finish_reason", length = 80)
    private String finishReason;

    @Column(name = "validation_status", length = 40)
    private String validationStatus;

    @Column(name = "failure_category", length = 120)
    private String failureCategory;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "artifact_type", length = 80)
    private String artifactType;

    @Column(name = "artifact_storage_key", columnDefinition = "TEXT")
    private String artifactStorageKey;

    @Column(name = "artifact_checksum", length = 128)
    private String artifactChecksum;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "payload_summary", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> payloadSummary;

    @Enumerated(EnumType.STRING)
    @Column(name = "privacy_classification", nullable = false, length = 40)
    private TelemetryPrivacyClassification privacyClassification;

    @Enumerated(EnumType.STRING)
    @Column(name = "redaction_status", nullable = false, length = 40)
    private TelemetryRedactionStatus redactionStatus;

    public static AiObservabilityEvent create(
            String idempotencyKey,
            String eventName,
            UUID projectId,
            UUID userId,
            String workflowId,
            String workflowRunId,
            String activityName,
            Integer activityAttempt,
            String stage,
            String promptName,
            String promptVersion,
            String modelName,
            String modelRoute,
            Integer inputTokens,
            Integer outputTokens,
            Integer cachedTokens,
            Integer thoughtsTokens,
            Integer totalTokens,
            Integer billableInputTokens,
            Integer billableOutputTokens,
            BigDecimal estimatedCostUsd,
            Long latencyMs,
            String finishReason,
            String validationStatus,
            String failureCategory,
            String failureReason,
            String artifactType,
            String artifactStorageKey,
            String artifactChecksum,
            Map<String, Object> payloadSummary
    ) {
        LocalDateTime now = LocalDateTime.now();
        return AiObservabilityEvent.builder()
                .aiEventId(UUID.randomUUID())
                .idempotencyKey(idempotencyKey)
                .eventName(eventName)
                .eventVersion(1)
                .occurredAt(now)
                .receivedAt(now)
                .projectId(projectId)
                .userId(userId)
                .workflowId(workflowId)
                .workflowRunId(workflowRunId)
                .activityName(activityName)
                .activityAttempt(activityAttempt)
                .stage(stage)
                .promptName(promptName)
                .promptVersion(promptVersion)
                .modelName(modelName)
                .modelRoute(modelRoute)
                .inputTokens(inputTokens)
                .outputTokens(outputTokens)
                .cachedTokens(cachedTokens)
                .thoughtsTokens(thoughtsTokens)
                .totalTokens(totalTokens)
                .billableInputTokens(billableInputTokens)
                .billableOutputTokens(billableOutputTokens)
                .estimatedCostUsd(estimatedCostUsd)
                .latencyMs(latencyMs)
                .finishReason(finishReason)
                .validationStatus(validationStatus)
                .failureCategory(failureCategory)
                .failureReason(failureReason)
                .artifactType(artifactType)
                .artifactStorageKey(artifactStorageKey)
                .artifactChecksum(artifactChecksum)
                .payloadSummary(new LinkedHashMap<>(payloadSummary == null ? Map.of() : payloadSummary))
                .privacyClassification(TelemetryPrivacyClassification.INTERNAL_OPERATIONAL)
                .redactionStatus(TelemetryRedactionStatus.REDACTED)
                .build();
    }
}
