package com.java.bukae.project.workflow.dto;

import java.util.Map;
import java.util.UUID;

public record ProjectWorkflowCreateGenerationSignal(
        UUID projectId,
        UUID generationRequestId,
        UUID briefVersionId,
        String generationMode,
        Integer variantCount,
        String selectedCreationMode,
        UUID benchmarkAnalysisId,
        UUID referenceTemplatePreparationId,
        Map<String, Object> referenceTemplatePayload,
        String payloadVersion,
        String sourceType,
        String outputProfile
) {
    public ProjectWorkflowCreateGenerationSignal(
            UUID projectId,
            UUID generationRequestId,
            UUID briefVersionId,
            String generationMode,
            Integer variantCount
    ) {
        this(projectId, generationRequestId, briefVersionId, generationMode, variantCount, "standard", null, null, null, null, null, null);
    }

    public ProjectWorkflowCreateGenerationSignal(
            UUID projectId,
            UUID generationRequestId,
            UUID briefVersionId,
            String generationMode,
            Integer variantCount,
            String selectedCreationMode,
            UUID benchmarkAnalysisId,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
        this(projectId, generationRequestId, briefVersionId, generationMode, variantCount,
                selectedCreationMode, benchmarkAnalysisId, referenceTemplatePreparationId,
                referenceTemplatePayload, null, null, null);
    }
}
