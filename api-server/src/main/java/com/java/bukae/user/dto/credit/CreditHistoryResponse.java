package com.java.bukae.user.dto.credit;

import com.java.bukae.user.entity.credit.CreditHistory;
import com.java.bukae.user.entity.credit.CreditType;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;

import java.time.LocalDateTime;

@Getter
@Builder
@Schema(description = "크레딧 변동 내역 응답")
public class CreditHistoryResponse {

    @Schema(description = "내역 ID")
    private Long id;

    @Schema(description = "변동 유형 (충전, 사용, 이벤트 등)")
    private CreditType type;

    @Schema(description = "변동 금액 (+증가, -감소)", example = "-500")
    private Long amount;

    @Schema(description = "변동 후 잔액 스냅샷", example = "1000")
    private Long balanceSnapshot;

    @Schema(description = "변동 사유", example = "영상 생성 (Job #1234)")
    private String description;

    @Schema(description = "발생 일시")
    private LocalDateTime createdAt;

    public static CreditHistoryResponse from(CreditHistory history) {
        return CreditHistoryResponse.builder()
                .id(history.getId())
                .type(history.getType())
                .amount(history.getAmount())
                .balanceSnapshot(history.getBalanceSnapshot())
                .description(history.getDescription())
                .createdAt(history.getCreatedAt())
                .build();
    }
}
