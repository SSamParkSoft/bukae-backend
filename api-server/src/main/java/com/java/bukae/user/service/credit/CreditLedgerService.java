package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.time.LocalDateTime;

@Service
@RequiredArgsConstructor
public class CreditLedgerService {
    private final CreditReservationService reservationService;
    private final CreditGrantService grantService;

    public CreditEvent grantPlan(UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
                                 long amount, LocalDateTime grantedAt) {
        return grantService.grantPlan(userId, subscriptionId, periodIndex, periodId, amount, grantedAt);
    }

    public CreditEvent grantTopUp(UUID userId, UUID purchaseId, long amount, LocalDateTime grantedAt) {
        return grantService.grantTopUp(userId, purchaseId, amount, grantedAt);
    }

    public CreditEvent refundUnusedTopUp(UUID userId, UUID purchaseId, LocalDateTime refundedAt) {
        return grantService.refundUnusedTopUp(userId, purchaseId, refundedAt);
    }

    public CreditEvent reserve(UUID userId, long amount, String idempotencyKey, UUID referenceId, String description) {
        return reservationService.reserve(userId, amount, idempotencyKey, referenceId, description);
    }
    public CreditEvent commit(UUID referenceId) {
        return reservationService.commitByReference(referenceId);
    }
    public CreditEvent settle(UUID referenceId, long committedAmount) {
        return reservationService.settleByReference(referenceId, committedAmount, CreditSettlementReason.SUCCESS);
    }
    public CreditEvent releaseSystemFailure(UUID referenceId) {
        return reservationService.settleByReference(referenceId, 0L, CreditSettlementReason.SYSTEM_FAILURE);
    }
    public CreditEvent releaseAmount(UUID referenceId, long releasedAmount) {
        return reservationService.settleReleaseAmountByReference(referenceId, releasedAmount);
    }
}
