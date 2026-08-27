package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.EnumSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundTransactionService {
    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final CreditLedgerService creditLedgerService;
    private final SubscriptionRefundPolicy refundPolicy;
    private final AccountLifecycleFence lifecycleFence;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;

    private static final EnumSet<BillingRenewalAttemptStatus> RENEWAL_BLOCKERS = EnumSet.of(
            BillingRenewalAttemptStatus.PENDING,
            BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    @Transactional
    public SubscriptionRefundPreparation prepare(UUID subscriptionId, LocalDateTime now) {
        UUID userId = subscriptionRepository.findById(subscriptionId)
                .map(Subscription::getUserId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return prepare(userId, subscriptionId, now);
    }

    @Transactional
    public SubscriptionRefundPreparation prepare(UUID userId, UUID subscriptionId, LocalDateTime now) {
        return prepare(userId, subscriptionId, now, null);
    }

    @Transactional
    public SubscriptionRefundPreparation prepare(UUID userId, UUID subscriptionId,
                                                 LocalDateTime now, Long expectedAmountKrw) {
        if (userId == null || subscriptionId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        lifecycleFence.requireActiveForAccountMutation(userId);
        Subscription subscription = lock(subscriptionId);
        if (!userId.equals(subscription.getUserId())) {
            throw new BusinessException(ErrorCode.NOT_FOUND);
        }
        if (subscription.getStatus() == SubscriptionStatus.REFUNDED
                && subscription.getRefundAttemptId() != null && subscription.getRefundAmountKrw() != null) {
            requireExpectedAmount(expectedAmountKrw, subscription.getRefundAmountKrw());
            return new SubscriptionRefundPreparation(subscriptionId, subscription.getRefundAttemptId(),
                    subscription.getRefundAmountKrw(), subscription.getRefundProviderStatus());
        }
        if ((subscription.getStatus() == SubscriptionStatus.REFUND_PENDING
                || subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED)
                && subscription.getRefundAttemptId() != null) {
            requireExpectedAmount(expectedAmountKrw, subscription.getRefundAmountKrw());
            return new SubscriptionRefundPreparation(subscriptionId, subscription.getRefundAttemptId(),
                    subscription.getRefundAmountKrw(), subscription.getRefundProviderStatus());
        }
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(subscriptionId, RENEWAL_BLOCKERS)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        List<SubscriptionPeriod> periods = periodRepository.findBySubscriptionIdForUpdate(subscriptionId);
        if (subscription.getProductCode() != ProductCode.PRO_SIX_MONTH
                || (subscription.getStatus() != SubscriptionStatus.ACTIVE
                    && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED)) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
        }
        SubscriptionPeriod current = periods.stream().filter(period -> contains(period, now)).findFirst().orElse(null);
        if (current != null && periodRepository.existsOutstandingPlanReservation(
                subscription.getUserId(), subscription.getSubscriptionId(), current.getSubscriptionPeriodId())) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
        }
        SubscriptionRefundPolicy.Decision decision = refundPolicy.calculate(periods, now,
                period -> periodRepository.existsCommittedPlanUsage(subscription.getUserId(),
                        subscription.getSubscriptionId(), period.getSubscriptionPeriodId()));
        List<SubscriptionPeriod> refundable = decision.periods();
        if (refundable.isEmpty()) throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
        long amount = decision.amountKrw();
        requireExpectedAmount(expectedAmountKrw, amount);
        UUID attemptId = UUID.randomUUID();
        for (SubscriptionPeriod period : refundable) period.prepareRefund(attemptId);
        boolean currentRefunded = current != null && refundable.contains(current);
        subscription.prepareRefund(attemptId, amount,
                currentRefunded ? current.getSubscriptionPeriodId() : null,
                current == null ? now : current.getPeriodEndAt(), now);
        if (currentRefunded) {
            var held = creditLedgerService.preparePlanRefund(
                    subscription.getUserId(), subscriptionId, current.getPeriodIndex(),
                    current.getSubscriptionPeriodId(), attemptId, now);
            if (current.getGrantedAt() != null && held.isEmpty()) {
                throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
            }
        }
        return new SubscriptionRefundPreparation(
                subscriptionId, attemptId, amount, SubscriptionRefundProviderStatus.PREPARED);
    }

    @Transactional
    public SubscriptionRefundPreparation markProviderCallStarted(UUID subscriptionId, UUID attemptId) {
        Subscription subscription = requireAttempt(lock(subscriptionId), attemptId);
        subscription.markRefundProviderCallStarted();
        return preparation(subscription);
    }

    @Transactional
    public SubscriptionRefundPreparation recordProviderStatus(
            UUID subscriptionId, UUID attemptId,
            SubscriptionRefundProviderStatus providerStatus, String reason) {
        Subscription subscription = requireAttempt(lock(subscriptionId), attemptId);
        List<SubscriptionPeriod> periods = periodRepository.findBySubscriptionIdForUpdate(subscriptionId);
        refunding(periods, attemptId).forEach(SubscriptionPeriod::markRefundReviewRequired);
        subscription.recordRefundProviderStatus(providerStatus, reason);
        return preparation(subscription);
    }

    @Transactional(readOnly = true)
    public SubscriptionRefundPreparation reconciliation(UUID subscriptionId) {
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        return reconciliation(subscription.getUserId(), subscriptionId);
    }

    @Transactional(readOnly = true)
    public SubscriptionRefundPreparation reconciliation(UUID userId, UUID subscriptionId) {
        if (userId == null || subscriptionId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (subscription.getRefundAttemptId() == null || subscription.getRefundProviderStatus() == null) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return preparation(subscription);
    }

    @Transactional
    public Subscription complete(UUID subscriptionId, UUID attemptId, LocalDateTime now) {
        Subscription subscription = requireAttempt(lock(subscriptionId), attemptId);
        List<SubscriptionPeriod> periods = periodRepository.findBySubscriptionIdForUpdate(subscriptionId);
        List<SubscriptionPeriod> refunding = refunding(periods, attemptId);
        SubscriptionPeriod preparedCurrent = preparedCurrent(periods, subscription);
        boolean currentRefunded = preparedCurrent != null;
        if (preparedCurrent != null) {
            creditLedgerService.completePlanRefund(subscription.getUserId(), subscriptionId, preparedCurrent.getPeriodIndex(),
                    preparedCurrent.getSubscriptionPeriodId(), attemptId, now);
        }
        refunding.forEach(period -> period.completeRefund(now));
        subscription.completeRefund(currentRefunded, subscription.getRefundEntitlementEndAt(), now);
        return subscription;
    }

    @Transactional
    public Subscription compensate(UUID subscriptionId, UUID attemptId, LocalDateTime now) {
        return compensate(subscriptionId, attemptId, now, null);
    }

    @Transactional
    public Subscription compensate(UUID subscriptionId, UUID attemptId, LocalDateTime now, String reason) {
        Subscription subscription = requireAttempt(lock(subscriptionId), attemptId);
        List<SubscriptionPeriod> periods = periodRepository.findBySubscriptionIdForUpdate(subscriptionId);
        List<SubscriptionPeriod> refunding = refunding(periods, attemptId);
        SubscriptionPeriod preparedCurrent = preparedCurrent(periods, subscription);
        if (preparedCurrent != null) {
            creditLedgerService.compensatePlanRefund(subscription.getUserId(), subscriptionId, preparedCurrent.getPeriodIndex(),
                    preparedCurrent.getSubscriptionPeriodId(), attemptId, now);
        }
        refunding.forEach(SubscriptionPeriod::compensateRefund);
        subscription.compensateRefund(reason);
        return subscription;
    }

    @Transactional
    public Subscription markReviewRequired(UUID subscriptionId, UUID attemptId, String reason) {
        Subscription subscription = requireAttempt(lock(subscriptionId), attemptId);
        List<SubscriptionPeriod> periods = periodRepository.findBySubscriptionIdForUpdate(subscriptionId);
        refunding(periods, attemptId).forEach(SubscriptionPeriod::markRefundReviewRequired);
        subscription.markRefundReviewRequired(reason);
        return subscription;
    }

    private Subscription lock(UUID id) {
        return subscriptionRepository.findByIdForUpdate(id)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private Subscription requireAttempt(Subscription subscription, UUID attemptId) {
        if (attemptId == null || !attemptId.equals(subscription.getRefundAttemptId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return subscription;
    }

    private List<SubscriptionPeriod> refunding(List<SubscriptionPeriod> periods, UUID attemptId) {
        return periods.stream().filter(period -> attemptId.equals(period.getRefundAttemptId())
                && (period.getStatus() == SubscriptionPeriodStatus.REFUND_PENDING
                    || period.getStatus() == SubscriptionPeriodStatus.REVIEW_REQUIRED)).toList();
    }

    private boolean contains(SubscriptionPeriod period, LocalDateTime at) {
        return !at.isBefore(period.getPeriodStartAt()) && at.isBefore(period.getPeriodEndAt());
    }

    private SubscriptionPeriod preparedCurrent(List<SubscriptionPeriod> periods, Subscription subscription) {
        if (subscription.getRefundCurrentPeriodId() == null) return null;
        return periods.stream()
                .filter(period -> period.getSubscriptionPeriodId().equals(subscription.getRefundCurrentPeriodId()))
                .findFirst()
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
    }

    private SubscriptionRefundPreparation preparation(Subscription subscription) {
        return new SubscriptionRefundPreparation(
                subscription.getSubscriptionId(), subscription.getRefundAttemptId(),
                subscription.getRefundAmountKrw(), subscription.getRefundProviderStatus());
    }

    private static void requireExpectedAmount(Long expectedAmountKrw, long calculatedAmountKrw) {
        if (expectedAmountKrw != null && expectedAmountKrw != calculatedAmountKrw) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
    }
}
