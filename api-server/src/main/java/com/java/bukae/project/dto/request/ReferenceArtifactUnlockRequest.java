package com.java.bukae.project.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import jakarta.validation.constraints.NotNull;

@JsonIgnoreProperties(ignoreUnknown = false)
public record ReferenceArtifactUnlockRequest(@NotNull ArtifactType artifactType) {
    public enum ArtifactType {
        PROMPT,
        REPORT
    }
}
