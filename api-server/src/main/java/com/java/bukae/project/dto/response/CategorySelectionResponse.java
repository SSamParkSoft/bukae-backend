package com.java.bukae.project.dto.response;

import java.util.UUID;

public record CategorySelectionResponse(
        UUID projectId,
        String category,
        String projectStatus,
        String currentStep
) {
}
