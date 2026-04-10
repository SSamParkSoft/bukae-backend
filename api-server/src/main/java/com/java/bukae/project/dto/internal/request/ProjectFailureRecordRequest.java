package com.java.bukae.project.dto.internal.request;

import java.util.UUID;

public record ProjectFailureRecordRequest(
        String signalName,
        String operationName,
        String failureStage,
        String failureCategory,
        String failureSummary,
        boolean retryable,
        String suggestedAction,
        String source,
        String occurredAt,
        String errorCode,
        String errorMessage,
        UUID planningSessionId,
        UUID generationRequestId
) {
}
