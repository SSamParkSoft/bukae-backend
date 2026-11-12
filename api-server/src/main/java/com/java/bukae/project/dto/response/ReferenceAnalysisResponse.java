package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.service.ReferenceAnalysisV3CanonicalResultValidator;
import com.java.bukae.project.service.ReferenceResultPublicMapper;
import io.swagger.v3.oas.annotations.media.Schema;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.List;
import java.util.UUID;

public record ReferenceAnalysisResponse(
        String schemaVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        String sourceUrl,
        String platform,
        String platformVideoId,
        @Schema(nullable = true) BigDecimal durationSec,
        @Schema(nullable = true) String title,
        @Schema(nullable = true) String memo,
        ReferenceAnalysisStatus status,
        ReferenceAnalysisFailureResponse failure,
        Map<String, Object> result,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        boolean promptAvailable,
        boolean reportAvailable,
        @JsonInclude(JsonInclude.Include.NON_NULL) ReferenceSourceMetadataResponse sourceMetadata,
        @JsonInclude(JsonInclude.Include.NON_NULL) List<UUID> categoryIds
) {
    public static final String SCHEMA_VERSION = "reference-analysis-response.v3";
    public static final String CANONICAL_RESULT_SCHEMA_VERSION = "reference_analysis.v3";
    public static final String VERSION_UNSUPPORTED_CODE = "REFERENCE_ANALYSIS_VERSION_UNSUPPORTED";
    private static final String VERSION_UNSUPPORTED_MESSAGE = "Reference analysis V3 결과를 사용할 수 없습니다.";

    public ReferenceAnalysisResponse(
            String schemaVersion, UUID referenceAnalysisId, UUID sourceId, String sourceUrl,
            String platform, String platformVideoId, BigDecimal durationSec, String title, String memo,
            ReferenceAnalysisStatus status, ReferenceAnalysisFailureResponse failure, Map<String, Object> result,
            LocalDateTime createdAt, LocalDateTime updatedAt, boolean promptAvailable, boolean reportAvailable,
            ReferenceSourceMetadataResponse sourceMetadata
    ) {
        this(schemaVersion, referenceAnalysisId, sourceId, sourceUrl, platform, platformVideoId,
                durationSec, title, memo, status, failure, result, createdAt, updatedAt,
                promptAvailable, reportAvailable, sourceMetadata, null);
    }

    public ReferenceAnalysisResponse(
            String schemaVersion, UUID referenceAnalysisId, UUID sourceId, String sourceUrl,
            String platform, String platformVideoId, BigDecimal durationSec, String title, String memo,
            ReferenceAnalysisStatus status, ReferenceAnalysisFailureResponse failure, Map<String, Object> result,
            LocalDateTime createdAt, LocalDateTime updatedAt, boolean promptAvailable, boolean reportAvailable
    ) {
        this(schemaVersion, referenceAnalysisId, sourceId, sourceUrl, platform, platformVideoId,
                durationSec, title, memo, status, failure, result, createdAt, updatedAt,
                promptAvailable, reportAvailable, null);
    }

    public ReferenceAnalysisResponse(
            String schemaVersion, UUID referenceAnalysisId, UUID sourceId, String sourceUrl,
            String platform, String platformVideoId, BigDecimal durationSec, String title, String memo,
            ReferenceAnalysisStatus status, ReferenceAnalysisFailureResponse failure, Map<String, Object> result,
            LocalDateTime createdAt, LocalDateTime updatedAt
    ) {
        this(schemaVersion, referenceAnalysisId, sourceId, sourceUrl, platform, platformVideoId,
                durationSec, title, memo, status, failure, result, createdAt, updatedAt, false, false);
    }

    public static ReferenceAnalysisResponse from(ReferenceAnalysis analysis) {
        return from(analysis, isV2Schema(analysis), false);
    }

    public static ReferenceAnalysisResponse from(ReferenceAnalysis analysis, boolean v2Compatible) {
        return from(analysis, v2Compatible, false);
    }

    public static ReferenceAnalysisResponse from(
            ReferenceAnalysis analysis,
            boolean v2Compatible,
            boolean proArtifactsAvailable
    ) {
        return from(analysis, v2Compatible, proArtifactsAvailable, false, false);
    }

    public static ReferenceAnalysisResponse from(
            ReferenceAnalysis analysis, boolean v2Compatible, boolean proArtifactsAvailable,
            boolean errorContractV2, boolean includeCategories
    ) {
        boolean versionUnsupported = analysis.getStatus() == ReferenceAnalysisStatus.COMPLETED && !v2Compatible;
        ReferenceAnalysisStatus publicStatus = versionUnsupported
                ? ReferenceAnalysisStatus.FAILED
                : analysis.getStatus();
        return new ReferenceAnalysisResponse(
                SCHEMA_VERSION,
                analysis.getReferenceAnalysisId(),
                analysis.getSourceId(),
                analysis.getSourceUrl(),
                analysis.getPlatform(),
                analysis.getPlatformVideoId(),
                duration(analysis),
                analysis.getTitle(),
                analysis.getMemo(),
                publicStatus,
                versionUnsupported ? versionUnsupportedFailure() : failure(analysis.getFailure(), errorContractV2),
                publicStatus == ReferenceAnalysisStatus.COMPLETED
                        ? ReferenceResultPublicMapper.withoutPrivateMediaIdentity(analysis.getResultPayload())
                        : null,
                analysis.getCreatedAt(),
                analysis.getUpdatedAt(),
                proArtifactsAvailable,
                proArtifactsAvailable,
                ReferenceSourceMetadataResponse.from(analysis.getSourceMetadata()),
                errorContractV2 && includeCategories
                        ? analysis.getCategories().stream().map(category -> category.getCategoryId()).toList() : null
        );
    }

    /** Project after admission coalescing so concurrent legacy/v2 callers never share wire contracts. */
    public ReferenceAnalysisResponse forErrorContract(boolean errorContractV2) {
        if (errorContractV2 || failure == null || VERSION_UNSUPPORTED_CODE.equals(failure.code())) return this;
        String storedCode = "REFERENCE_DURATION_CONTRACT_INVALID".equals(failure.code())
                ? "DURATION_CONTRACT_INVALID" : failure.code();
        ReferenceFailure stored;
        try { stored = ReferenceFailure.valueOf(storedCode); }
        catch (IllegalArgumentException unknown) { stored = ReferenceFailure.INTERNAL; }
        return new ReferenceAnalysisResponse(schemaVersion, referenceAnalysisId, sourceId, sourceUrl,
                platform, platformVideoId, durationSec, title, memo, status, failure(stored, false), result,
                createdAt, updatedAt, promptAvailable, reportAvailable, sourceMetadata, null);
    }

    private static boolean isV2Schema(ReferenceAnalysis analysis) {
        if (analysis.getStatus() != ReferenceAnalysisStatus.COMPLETED
                || analysis.getDurationSec() == null
                || analysis.getResultPayload() == null) {
            return false;
        }
        try {
            new ReferenceAnalysisV3CanonicalResultValidator().validate(
                    analysis.getResultPayload(), analysis.getDurationSec());
            return true;
        } catch (RuntimeException invalidV2Result) {
            return false;
        }
    }

    private static BigDecimal duration(ReferenceAnalysis analysis) {
        return switch (analysis.getStatus()) {
            case QUEUED, METADATA_PENDING -> null;
            default -> analysis.getDurationSec();
        };
    }

    private static ReferenceAnalysisFailureResponse versionUnsupportedFailure() {
        return new ReferenceAnalysisFailureResponse(VERSION_UNSUPPORTED_CODE, VERSION_UNSUPPORTED_MESSAGE, false);
    }

    private static ReferenceAnalysisFailureResponse failure(ReferenceFailure failure, boolean errorContractV2) {
        if (errorContractV2) return ReferenceFailurePublicMapper.failure(failure, false);
        if (failure == null) {
            return null;
        }
        String code = switch (failure) {
            case PROVIDER_RATE_LIMITED -> "PROVIDER_RATE_LIMITED";
            case SOURCE_UNAVAILABLE -> "SOURCE_UNAVAILABLE";
            case SOURCE_AGE_RESTRICTED -> "SOURCE_AGE_RESTRICTED";
            case SOURCE_ACCESS_RESTRICTED -> "SOURCE_ACCESS_RESTRICTED";
            case DURATION_CONTRACT_INVALID -> "REFERENCE_DURATION_CONTRACT_INVALID";
            default -> "INTERNAL";
        };
        String message = switch (code) {
            case "PROVIDER_RATE_LIMITED" -> "AI provider rate limit이 발생했습니다.";
            case "SOURCE_UNAVAILABLE" -> "원본 영상을 준비할 수 없습니다.";
            case "SOURCE_AGE_RESTRICTED" -> "연령 제한이 있는 영상은 분석할 수 없습니다. 다른 영상 링크를 입력해 주세요.";
            case "SOURCE_ACCESS_RESTRICTED" -> "원본 플랫폼에서 접근이 제한된 영상입니다. 공개된 다른 영상 링크를 입력해 주세요.";
            case "REFERENCE_DURATION_CONTRACT_INVALID" -> "원본 영상 duration 계약이 올바르지 않습니다.";
            default -> "Reference analysis를 처리하지 못했습니다.";
        };
        return new ReferenceAnalysisFailureResponse(code, message, false);
    }
}
