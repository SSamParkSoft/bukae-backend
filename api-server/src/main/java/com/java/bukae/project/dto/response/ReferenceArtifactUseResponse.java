package com.java.bukae.project.dto.response;

import com.java.bukae.project.dto.request.ReferenceArtifactUseRequest;

import java.util.UUID;

public record ReferenceArtifactUseResponse(
        UUID referenceAnalysisId,
        ReferenceArtifactUseRequest.ArtifactType artifactType,
        boolean allowed
) {
}
