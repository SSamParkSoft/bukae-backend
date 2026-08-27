package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CommonReferenceAnalysisResponse(
        UUID commonAnalysisId,
        String schemaVersion,
        List<UUID> sourceIds,
        CommonReferenceAnalysisStatus status,
        ReferenceFailure failure,
        Map<String, Object> result,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<CommonThumbnailSlot> thumbnailMosaic
) {
    public static final String SCHEMA_VERSION = "reference-common-response.v2";

    public record CommonThumbnailSlot(UUID sourceId, String platform, String thumbnailUrl) {
    }

    public static CommonReferenceAnalysisResponse from(CommonReferenceAnalysis analysis) {
        return from(analysis, List.of());
    }

    public static CommonReferenceAnalysisResponse from(
            CommonReferenceAnalysis analysis,
            List<CommonThumbnailSlot> thumbnailMosaic
    ) {
        return new CommonReferenceAnalysisResponse(
                analysis.getCommonAnalysisId(),
                SCHEMA_VERSION,
                List.copyOf(analysis.getSourceIds()),
                analysis.getStatus(),
                analysis.getFailure(),
                analysis.getResultPayload(),
                analysis.getCreatedAt(),
                analysis.getUpdatedAt(),
                thumbnailMosaic == null ? List.of() : List.copyOf(thumbnailMosaic)
        );
    }
}
