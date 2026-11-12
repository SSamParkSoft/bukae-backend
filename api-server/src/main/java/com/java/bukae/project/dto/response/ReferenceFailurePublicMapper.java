package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceFailure;

/** Explicit v2 presentation only; stored failures and workflow retry policy remain independent. */
public final class ReferenceFailurePublicMapper {
    private ReferenceFailurePublicMapper() { }

    public static boolean isV2(String contract) {
        return "v2".equals(contract);
    }

    public static ReferenceFailure legacyFailure(ReferenceFailure failure) {
        if (failure == null) return null;
        return switch (failure) {
            case KOREAN_NARRATIVE_REQUIRED, MODEL_OUTPUT_INVALID, PROVIDER_TEMPORARY_ERROR -> ReferenceFailure.INTERNAL;
            default -> failure;
        };
    }

    public static ReferenceAnalysisFailureResponse failure(ReferenceFailure failure, boolean ideation) {
        if (failure == null) return null;
        String work = ideation ? "기획" : "분석";
        String message = switch (failure) {
            case KOREAN_NARRATIVE_REQUIRED -> "한국어 " + work + " 결과를 만들지 못했어요. 잠시 후 다시 시도해 주세요.";
            case MODEL_OUTPUT_INVALID -> work + " 결과가 필요한 형식을 갖추지 못했어요. 잠시 후 다시 시도해 주세요.";
            case PROVIDER_TEMPORARY_ERROR -> work + " 중 일시적인 연결 문제가 발생했어요. 잠시 후 다시 시도해 주세요.";
            case PROVIDER_RATE_LIMITED -> work + " 요청이 잠시 몰렸어요. 잠시 후 다시 시도해 주세요.";
            case SOURCE_UNAVAILABLE -> "현재 원본 영상을 가져올 수 없어요. 원본 링크와 공개 상태를 확인해 주세요.";
            case SOURCE_AGE_RESTRICTED -> "연령 제한이 없는 공개 영상 링크를 사용해 주세요.";
            case SOURCE_ACCESS_RESTRICTED -> "비공개이거나 접근이 제한된 영상이에요. 공개된 다른 영상 링크를 사용해 주세요.";
            case INVALID_INPUT, UNSUPPORTED_PLATFORM -> "올바른 지원 플랫폼 영상 링크를 사용해 주세요.";
            case METADATA_UNAVAILABLE -> "영상 정보를 확인할 수 없어요. 원본 링크와 공개 상태를 확인해 주세요.";
            case DURATION_EXCEEDED -> "분석할 수 있는 영상 길이를 넘었어요.";
            case DURATION_CONTRACT_INVALID -> "영상 길이를 확인할 수 없어요. 다른 영상 링크를 사용해 주세요.";
            case EXPIRED -> "보관 기간이 지난 결과예요.";
            default -> "요청을 처리하는 중 문제가 발생했어요. 목록에서 작업 상태를 확인해 주세요.";
        };
        // User-initiated fresh execution is allowed only for these known terminal failures.
        boolean retryable = switch (failure) {
            case KOREAN_NARRATIVE_REQUIRED, MODEL_OUTPUT_INVALID, PROVIDER_TEMPORARY_ERROR, PROVIDER_RATE_LIMITED -> true;
            default -> false;
        };
        String code = failure == ReferenceFailure.DURATION_CONTRACT_INVALID
                ? "REFERENCE_DURATION_CONTRACT_INVALID" : failure.name();
        return new ReferenceAnalysisFailureResponse(code, message, retryable);
    }
}
