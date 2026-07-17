package com.java.bukae.user.dto.account;

import java.util.List;

public record WithdrawalCheckResponse(
        boolean allowed,
        String code,
        List<WithdrawalBlockerResponse> blockers
) {
    public WithdrawalCheckResponse {
        blockers = blockers == null ? List.of() : List.copyOf(blockers);
    }

    public static WithdrawalCheckResponse allowedResponse() {
        return new WithdrawalCheckResponse(true, "ACCOUNT_WITHDRAWAL_ALLOWED", List.of());
    }

    public static WithdrawalCheckResponse blocked(List<WithdrawalBlockerResponse> blockers) {
        return new WithdrawalCheckResponse(false, "ACCOUNT_WITHDRAWAL_BLOCKED", blockers);
    }
}
