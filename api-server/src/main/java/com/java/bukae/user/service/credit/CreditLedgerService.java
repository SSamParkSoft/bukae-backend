package com.java.bukae.user.service.credit;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditSettlementReason;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.UUID;
import java.time.LocalDateTime;
import java.util.Optional;

@Service
@RequiredArgsConstructor
public class CreditLedgerService {
    private final CreditReservationService reservationService;
    private final CreditGrantService grantService;

    public CreditEvent grantPlan(UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
                                 long amount, LocalDateTime expiresAt, LocalDateTime grantedAt) {
        return grantService.grantPlan(userId, subscriptionId, periodIndex, periodId, amount, expiresAt, grantedAt);
    }

    public CreditEvent grantTopUp(UUID userId, UUID purchaseId, long amount, LocalDateTime grantedAt) {
        return grantService.grantTopUp(userId, purchaseId, amount, grantedAt);
    }

    public Optional<CreditEvent> prepareTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime requestedAt) {
        return grantService.prepareTopUpRefund(userId, purchaseId, attemptId, requestedAt);
    }

    public CreditEvent completeTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime completedAt) {
        return grantService.completeTopUpRefund(userId, purchaseId, attemptId, completedAt);
    }

    public CreditEvent compensateTopUpRefund(
            UUID userId, UUID purchaseId, UUID attemptId, LocalDateTime compensatedAt) {
        return grantService.compensateTopUpRefund(userId, purchaseId, attemptId, compensatedAt);
    }

    public Optional<CreditEvent> preparePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime requestedAt) {
        return grantService.preparePlanRefund(userId, subscriptionId, periodIndex, periodId, attemptId, requestedAt);
    }

    public Optional<CreditEvent> completePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime completedAt) {
        return grantService.completePlanRefund(userId, subscriptionId, periodIndex, periodId, attemptId, completedAt);
    }

    public Optional<CreditEvent> compensatePlanRefund(
            UUID userId, UUID subscriptionId, int periodIndex, UUID periodId,
            UUID attemptId, LocalDateTime compensatedAt) {
        return grantService.compensatePlanRefund(userId, subscriptionId, periodIndex, periodId, attemptId, compensatedAt);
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

    public Optional<CreditEvent> releaseSystemFailureIfPresent(UUID referenceId) {
        return reservationService.releaseSystemFailureIfPresent(referenceId);
    }
    public CreditEvent releaseAmount(UUID referenceId, long releasedAmount) {
        return reservationService.settleReleaseAmountByReference(referenceId, releasedAmount);
    }
}
