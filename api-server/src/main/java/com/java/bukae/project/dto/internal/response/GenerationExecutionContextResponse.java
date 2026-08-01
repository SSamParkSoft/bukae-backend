package com.java.bukae.project.dto.internal.response;

import java.util.Map;
import java.util.UUID;

public record GenerationExecutionContextResponse(
        UUID projectId,
        UUID generationRequestId,
        UUID briefVersionId,
        String generationMode,
        int variantCount,
        String selectedCreationMode,
        UUID benchmarkAnalysisId,
        UUID referenceTemplatePreparationId,
        Map<String, Object> referenceTemplate,
        Map<String, Object> referenceTemplatePreparation,
        Map<String, Object> referenceTemplatePayload,
        String promptBundleVersion,
        String modelRouteVersion,
        Map<String, Object> projectBrief,
        Map<String, Object> adaptationRules,
        Map<String, Object> riskReport,
        Map<String, Object> canonicalSlotState,
        Map<String, Object> benchmarkProfile,
        Map<String, Object> benchmarkDna,
        Map<String, Object> analysisRawPayload,
        Map<String, Object> productFactSheet
) {
}
