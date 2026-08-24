package com.java.bukae.user.dto.credit;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;

@Getter
@Builder
@Schema(description = "사용자 크레딧 현황 응답")
public class CreditResponse {

    @Schema(description = "현재 보유 크레딧 잔액", example = "1500")
    private Long balance;

    @Schema(description = "요금제 이름", example = "beta")
    private String planName;

    private CurrentSubscriptionState membershipState;

    public static CreditResponse from(Long balance) {
        return CreditResponse.builder()
                .balance(balance)
                .build();
    }
}
