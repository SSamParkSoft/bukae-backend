package com.java.bukae.project.dto.internal.response;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PlanningExecutionContextResponse(
        UUID projectId,
        String category,
        UUID planningSessionId,
        String planningMode,
        String projectStatus,
        String currentStep,
        Map<String, Object> benchmarkProfile,
        Map<String, Object> benchmarkDna,
        Map<String, Object> benchmarkRiskReport,
        Map<String, Object> analysisRawPayload,
        Map<String, Object> intakeContext,
        Map<String, Object> productFactSheet,
        Map<String, Object> canonicalSlotState,
        Map<String, Object> planningArtifacts,
        List<Map<String, Object>> messages,
        Map<String, Object> latestBrief,
        Map<String, Object> latestGenerationFeedback,
        String selectedCreationMode,
        UUID referenceTemplatePreparationId,
        Map<String, Object> referenceTemplatePreparation,
        Map<String, Object> referenceTemplatePayload
) {
}
