package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowCreateGenerationSignal(
        UUID projectId,
        UUID generationRequestId,
        UUID briefVersionId,
        String generationMode,
        Integer variantCount
) {
}
