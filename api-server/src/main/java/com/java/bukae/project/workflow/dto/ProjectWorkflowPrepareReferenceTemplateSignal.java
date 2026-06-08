package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowPrepareReferenceTemplateSignal(
        UUID projectId,
        UUID preparationId,
        UUID benchmarkAnalysisId,
        String scriptSourceChoice
) {
}
