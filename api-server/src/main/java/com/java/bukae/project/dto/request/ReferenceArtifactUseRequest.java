package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotNull;

public record ReferenceArtifactUseRequest(@NotNull ArtifactType artifactType) {
    public enum ArtifactType {
        PROMPT,
        REPORT
    }
}
