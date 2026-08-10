package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceGuideGenerationResponse(
        UUID referenceAnalysisId,
        UUID projectId,
        UUID generationRequestId,
        String status,
        GeneratedArtifactResponse guideArtifact,
        GeneratedArtifactResponse scriptArtifact,
        FailureSurfaceResponse failure,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static ReferenceGuideGenerationResponse queued(
            UUID referenceAnalysisId,
            UUID projectId,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        return new ReferenceGuideGenerationResponse(
                referenceAnalysisId, projectId, null, GenerationStatus.QUEUED.name(),
                null, null, null, createdAt, updatedAt);
    }
}
