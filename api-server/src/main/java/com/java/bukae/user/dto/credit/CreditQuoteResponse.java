package com.java.bukae.user.dto.credit;

import com.java.bukae.user.service.credit.CreditOperation;
import com.java.bukae.user.service.credit.CreditTier;
import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "작업 실행 전 서버 권위 예상 크레딧")
public record CreditQuoteResponse(
        @Schema(description = "작업 유형", example = "ANALYSIS") CreditOperation operation,
        @Schema(description = "영상 길이(초)", example = "61") Double durationSec,
        @Schema(description = "영상 길이 구간", example = "TWO_MINUTE") CreditTier tier,
        @Schema(description = "예상 차감 크레딧", example = "350") long requiredCredits
) {
}
