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
        LocalDateTime updatedAt
) {
    public static CommonReferenceAnalysisResponse from(CommonReferenceAnalysis analysis) {
        return new CommonReferenceAnalysisResponse(
                analysis.getCommonAnalysisId(),
                "reference-common.v1",
                analysis.getSourceIds(),
                analysis.getStatus(),
                analysis.getFailure(),
                analysis.getResultPayload(),
                analysis.getCreatedAt(),
                analysis.getUpdatedAt()
        );
    }
}
