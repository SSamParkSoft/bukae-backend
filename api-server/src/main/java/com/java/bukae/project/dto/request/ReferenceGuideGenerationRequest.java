package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotBlank;

public record ReferenceGuideGenerationRequest(
        @NotBlank String outputProfile
) {
}
