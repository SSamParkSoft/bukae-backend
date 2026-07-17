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
    REFUND("환불", true), // + (취소로 인한 반환이므로 입금 성격)
    PURCHASE_REFUND("구매 환불 회수", false),
    SUBSCRIPTION_REFUND("구독 환불 회수", false),
    ADMIN("관리자 조정", true), // +/-
    ACCOUNT_WITHDRAWAL("회원탈퇴 잔액 종료", false);

    private final String description;
    private final boolean isIncome; // 입금 성격 여부 (참고용)
}
