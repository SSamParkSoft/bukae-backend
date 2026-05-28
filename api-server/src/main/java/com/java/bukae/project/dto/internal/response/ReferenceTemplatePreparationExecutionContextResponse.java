package com.java.bukae.project.dto.internal.response;

import java.util.Map;
import java.util.UUID;

public record ReferenceTemplatePreparationExecutionContextResponse(
        UUID projectId,
        UUID preparationId,
        UUID benchmarkAnalysisId,
        Map<String, Object> benchmarkProfile,
        Map<String, Object> benchmarkDna,
        Map<String, Object> analysisRawPayload
) {
}
