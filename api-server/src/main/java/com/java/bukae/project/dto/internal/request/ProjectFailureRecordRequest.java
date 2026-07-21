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
        UUID attemptId,
        UUID generationRequestId,
        UUID referenceTemplatePreparationId,
        UUID benchmarkSubmissionId
) {
    public ProjectFailureRecordRequest(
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
            UUID attemptId,
            UUID generationRequestId,
            UUID referenceTemplatePreparationId
    ) {
        this(
                signalName,
                operationName,
                failureStage,
                failureCategory,
                failureSummary,
                retryable,
                suggestedAction,
                source,
                occurredAt,
                errorCode,
                errorMessage,
                planningSessionId,
                attemptId,
                generationRequestId,
                referenceTemplatePreparationId,
                null
        );
    }

    public ProjectFailureRecordRequest(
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
            UUID attemptId,
            UUID generationRequestId
    ) {
        this(
                signalName,
                operationName,
                failureStage,
                failureCategory,
                failureSummary,
                retryable,
                suggestedAction,
                source,
                occurredAt,
                errorCode,
                errorMessage,
                planningSessionId,
                attemptId,
                generationRequestId,
                null,
                null
        );
    }

    public ProjectFailureRecordRequest(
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
        this(
                signalName,
                operationName,
                failureStage,
                failureCategory,
                failureSummary,
                retryable,
                suggestedAction,
                source,
                occurredAt,
                errorCode,
                errorMessage,
                planningSessionId,
                null,
                generationRequestId,
                null,
                null
        );
    }
}
