package com.java.bukae.project.ideation;

import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;

import java.util.UUID;

public record ReferenceIdeationArtifactUseResponse(
        UUID commonAnalysisId,
        ReferenceArtifactUseRequest.ArtifactType artifactType,
        boolean allowed
) {
}
