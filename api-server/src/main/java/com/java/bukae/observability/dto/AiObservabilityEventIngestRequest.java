package com.java.bukae.observability.dto;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

public record AiObservabilityEventIngestRequest(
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
}
