package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.service.ReferenceResultPublicMapper;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record ReferenceAnalysisResponse(
        UUID referenceAnalysisId,
        UUID sourceId,
        String schemaVersion,
        String sourceUrl,
        String platform,
        String platformVideoId,
        String title,
        String memo,
        ReferenceAnalysisStatus status,
        ReferenceFailure failure,
        Map<String, Object> result,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static ReferenceAnalysisResponse from(ReferenceAnalysis analysis) {
        return new ReferenceAnalysisResponse(
                analysis.getReferenceAnalysisId(),
                analysis.getSourceId(),
                "reference-individual.v1",
                analysis.getSourceUrl(),
                analysis.getPlatform(),
                analysis.getPlatformVideoId(),
                analysis.getTitle(),
                analysis.getMemo(),
                analysis.getStatus(),
                analysis.getFailure(),
                ReferenceResultPublicMapper.withoutPrivateMediaIdentity(analysis.getResultPayload()),
                analysis.getCreatedAt(),
                analysis.getUpdatedAt()
        );
    }
}
