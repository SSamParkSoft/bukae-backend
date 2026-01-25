package com.java.bukae.user.entity.credit;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/**
 * [크레딧 거래 유형]
 * <p>
 * 자금의 흐름 성격을 정의하여, 추후 정산 및 통계의 기준이 됩니다.
 * </p>
 */
@Getter
@RequiredArgsConstructor
public enum CreditType {

    CHARGE("유료 충전", true), // +
    USE("서비스 사용", false), // -
    EVENT("이벤트 지급", true), // +
    REFUND("환불", false), // - (실제론 +가 될수도 있지만 비즈니스적으론 '취소' 개념)
    ADMIN("관리자 조정", true); // +/-

    private final String description;
    private final boolean isIncome; // 입금 성격 여부 (참고용)
}
