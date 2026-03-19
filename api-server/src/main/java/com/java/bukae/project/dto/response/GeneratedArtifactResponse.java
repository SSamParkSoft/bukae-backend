package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GeneratedArtifact;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record GeneratedArtifactResponse(
        UUID generatedArtifactId,
        String artifactType,
        int artifactVersion,
        String storageKey,
        String publicUrl,
        String contentChecksum,
        Map<String, Object> metadata,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static GeneratedArtifactResponse from(GeneratedArtifact artifact) {
        return new GeneratedArtifactResponse(
                artifact.getGeneratedArtifactId(),
                artifact.getArtifactType().name(),
                artifact.getArtifactVersion(),
                artifact.getStorageKey(),
                artifact.getPublicUrl(),
                artifact.getContentChecksum(),
                artifact.getMetadata(),
                artifact.getCreatedAt(),
                artifact.getUpdatedAt()
        );
    }
}
