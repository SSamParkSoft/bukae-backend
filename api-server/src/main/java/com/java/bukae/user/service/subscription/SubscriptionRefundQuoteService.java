package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundQuoteService {
    private static final EnumSet<BillingRenewalAttemptStatus> RENEWAL_BLOCKERS = EnumSet.of(
            BillingRenewalAttemptStatus.PENDING,
            BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final SubscriptionRepository subscriptionRepository;
    private final SubscriptionPeriodRepository periodRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final SubscriptionRefundPolicy refundPolicy;
    private final SubscriptionRefundPort refundPort;
    private final Clock applicationClock;

    @Transactional(readOnly = true)
    public SubscriptionRefundQuoteResponse quote(UUID userId, UUID subscriptionId) {
        if (userId == null || subscriptionId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        Subscription subscription = subscriptionRepository.findById(subscriptionId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!refundPort.enabled()) {
            return ineligible("REFUND_PROVIDER_UNAVAILABLE");
        }
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(),
                com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE);
        if (subscription.getProductCode() != ProductCode.PRO_SIX_MONTH
                || (subscription.getStatus() != SubscriptionStatus.ACTIVE
                    && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED)) {
            return ineligible("SUBSCRIPTION_REFUND_NOT_ALLOWED");
        }
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(
                subscriptionId, RENEWAL_BLOCKERS)) {
            return ineligible("RENEWAL_IN_PROGRESS");
        }
        List<SubscriptionPeriod> periods = periodRepository
                .findBySubscriptionIdOrderByPeriodIndex(subscriptionId);
        SubscriptionPeriod current = periods.stream()
                .filter(period -> contains(period, now))
                .findFirst().orElse(null);
        if (current != null && periodRepository.existsOutstandingPlanReservation(
                subscription.getUserId(), subscription.getSubscriptionId(), current.getSubscriptionPeriodId())) {
            return ineligible("CREDIT_RESERVATION_IN_PROGRESS");
        }
        SubscriptionRefundPolicy.Decision decision = refundPolicy.calculate(periods, now,
                period -> periodRepository.existsCommittedPlanUsage(subscription.getUserId(),
                        subscription.getSubscriptionId(), period.getSubscriptionPeriodId()));
        if (decision.periods().isEmpty() || decision.amountKrw() <= 0L) {
            return ineligible("NO_REFUNDABLE_PERIODS");
        }
        return new SubscriptionRefundQuoteResponse(true, decision.amountKrw(), null);
    }

    private static SubscriptionRefundQuoteResponse ineligible(String reason) {
        return new SubscriptionRefundQuoteResponse(false, 0L, reason);
    }

    private static boolean contains(SubscriptionPeriod period, LocalDateTime at) {
        return !at.isBefore(period.getPeriodStartAt()) && at.isBefore(period.getPeriodEndAt());
    }
}
