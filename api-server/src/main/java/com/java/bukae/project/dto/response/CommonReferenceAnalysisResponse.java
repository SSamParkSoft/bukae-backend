package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record CommonReferenceAnalysisResponse(
        String schemaVersion,
        UUID commonAnalysisId,
        List<UUID> sourceIds,
        String title,
        CommonReferenceAnalysisStatus status,
        ReferenceAnalysisFailureResponse failure,
        Map<String, Object> result,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        List<CommonThumbnailSlot> thumbnailMosaic
) {
    public static final String SCHEMA_VERSION = "reference-common-response.v3";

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
                SCHEMA_VERSION,
                analysis.getCommonAnalysisId(),
                List.copyOf(analysis.getSourceIds()),
                analysis.getTitle(),
                analysis.getStatus(),
                failure(analysis.getFailure()),
                analysis.getStatus() == CommonReferenceAnalysisStatus.COMPLETED ? analysis.getResultPayload() : null,
                analysis.getCreatedAt(),
                analysis.getUpdatedAt(),
                thumbnailMosaic == null ? List.of() : List.copyOf(thumbnailMosaic)
        );
    }

    private static ReferenceAnalysisFailureResponse failure(com.java.bukae.project.entity.ReferenceFailure failure) {
        if (failure == null) return null;
        String code = switch (failure) {
            case PROVIDER_RATE_LIMITED -> "PROVIDER_RATE_LIMITED";
            case SOURCE_UNAVAILABLE -> "SOURCE_UNAVAILABLE";
            case DURATION_CONTRACT_INVALID -> "REFERENCE_DURATION_CONTRACT_INVALID";
            default -> "INTERNAL";
        };
        String message = switch (code) {
            case "PROVIDER_RATE_LIMITED" -> "AI provider rate limit이 발생했습니다.";
            case "SOURCE_UNAVAILABLE" -> "원본 영상을 준비할 수 없습니다.";
            case "REFERENCE_DURATION_CONTRACT_INVALID" -> "원본 영상 duration 계약이 올바르지 않습니다.";
            default -> "Reference analysis를 처리하지 못했습니다.";
        };
        return new ReferenceAnalysisFailureResponse(code, message, false);
    }
}
