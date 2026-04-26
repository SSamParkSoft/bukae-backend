package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GeneratedArtifact;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Schema(description = "생성 artifact metadata 응답")
public record GeneratedArtifactResponse(
        @Schema(description = "Generated artifact UUID")
        UUID generatedArtifactId,
        @Schema(description = "Artifact type", example = "GUIDE_JSON")
        String artifactType,
        @Schema(description = "Artifact version", example = "1")
        int artifactVersion,
        @Schema(description = "Storage key")
        String storageKey,
        @Schema(description = "Public URL. 없으면 null")
        String publicUrl,
        @Schema(description = "Content checksum")
        String contentChecksum,
        @Schema(description = "Artifact metadata. content 원문이 포함될 수 있다.")
        Map<String, Object> metadata,
        @Schema(description = "생성 일시")
        LocalDateTime createdAt,
        @Schema(description = "수정 일시")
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
