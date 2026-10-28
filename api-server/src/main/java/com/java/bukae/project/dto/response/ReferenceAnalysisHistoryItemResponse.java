package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record ReferenceAnalysisHistoryItemResponse(
        UUID referenceAnalysisId,
        UUID sourceId,
        @Schema(nullable = true) String title,
        String platform,
        String platformVideoId,
        ReferenceAnalysisStatus status,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<UUID> categoryIds,
        boolean promptAvailable,
        boolean reportAvailable,
        @JsonInclude(JsonInclude.Include.NON_NULL) ReferenceSourceMetadataSummary sourceMetadata
) {
    public ReferenceAnalysisHistoryItemResponse(
            UUID referenceAnalysisId, UUID sourceId, String title, String platform, String platformVideoId,
            ReferenceAnalysisStatus status, LocalDateTime createdAt, LocalDateTime updatedAt, List<UUID> categoryIds,
            boolean promptAvailable, boolean reportAvailable
    ) {
        this(referenceAnalysisId, sourceId, title, platform, platformVideoId, status, createdAt, updatedAt,
                categoryIds, promptAvailable, reportAvailable, null);
    }

    public ReferenceAnalysisHistoryItemResponse(
            UUID referenceAnalysisId, UUID sourceId, String title, String platform, String platformVideoId,
            ReferenceAnalysisStatus status, LocalDateTime createdAt, LocalDateTime updatedAt, List<UUID> categoryIds
    ) {
        this(referenceAnalysisId, sourceId, title, platform, platformVideoId, status, createdAt, updatedAt,
                categoryIds, false, false);
    }

    public static ReferenceAnalysisHistoryItemResponse from(ReferenceAnalysis analysis) {
        return from(analysis, false);
    }

    public static ReferenceAnalysisHistoryItemResponse from(ReferenceAnalysis analysis, boolean proArtifactsAvailable) {
        return new ReferenceAnalysisHistoryItemResponse(
                analysis.getReferenceAnalysisId(),
                analysis.getSourceId(),
                analysis.getTitle(),
                analysis.getPlatform(),
                analysis.getPlatformVideoId(),
                analysis.getStatus(),
                analysis.getCreatedAt(),
                analysis.getUpdatedAt(),
                analysis.getCategories().stream().map(category -> category.getCategoryId()).toList(),
                proArtifactsAvailable,
                proArtifactsAvailable,
                ReferenceSourceMetadataSummary.from(analysis.getSourceMetadata())
        );
    }
}
