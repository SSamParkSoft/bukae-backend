package com.java.bukae.project.ideation;

import com.java.bukae.project.dto.response.ReferenceAnalysisFailureResponse;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ReferenceIdeationResponse(
        String schemaVersion,
        UUID referenceIdeationId,
        List<UUID> sourceIds,
        List<Source> sources,
        CommonReferenceAnalysisStatus status,
        ReferenceAnalysisFailureResponse failure,
        Map<String, Object> result,
        boolean promptAvailable,
        boolean reportAvailable,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static final String SCHEMA_VERSION = "reference-ideation-response.v1";

    public record Source(UUID sourceId, UUID referenceAnalysisId, String platform, String platformVideoId,
                         String sourceUrl, String thumbnailUrl) { }

    public static ReferenceIdeationResponse from(CommonReferenceAnalysis analysis, List<Source> sources) {
        return from(analysis, sources, false);
    }

    public static ReferenceIdeationResponse from(
            CommonReferenceAnalysis analysis,
            List<Source> sources,
            boolean proArtifactsAvailable
    ) {
        return new ReferenceIdeationResponse(SCHEMA_VERSION, analysis.getCommonAnalysisId(),
                List.copyOf(analysis.getSourceIds()), sources == null ? List.of() : List.copyOf(sources),
                analysis.getStatus(), failure(analysis),
                analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED ? analysis.getResultPayload() : null,
                proArtifactsAvailable, proArtifactsAvailable,
                analysis.getCreatedAt(), analysis.getUpdatedAt());
    }

    private static ReferenceAnalysisFailureResponse failure(CommonReferenceAnalysis analysis) {
        if (analysis.getFailure() == null) return null;
        return new ReferenceAnalysisFailureResponse("INTERNAL", "Reference ideation을 처리하지 못했습니다.", false);
    }
}
