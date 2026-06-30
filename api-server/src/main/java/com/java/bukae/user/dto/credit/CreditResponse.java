package com.java.bukae.user.dto.credit;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

@Getter
@Builder
@Schema(description = "사용자 크레딧 현황 응답")
public class CreditResponse {

    @Schema(description = "현재 보유 크레딧 잔액", example = "1500")
    private Long balance;

    @Schema(description = "요금제 이름", example = "beta")
    private String planName;

    @Schema(description = "요금제 기본 제공 크레딧", example = "10000")
    private Long planTotal;

    public static CreditResponse from(Long balance) {
        return CreditResponse.builder()
                .balance(balance)
                .build();
    }
}
