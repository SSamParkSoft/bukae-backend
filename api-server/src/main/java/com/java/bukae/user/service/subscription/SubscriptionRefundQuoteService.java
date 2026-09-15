package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundQuoteService {
    private static final EnumSet<BillingRenewalAttemptStatus> RENEWAL_BLOCKERS = EnumSet.of(
            BillingRenewalAttemptStatus.PENDING, BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final PlanAccessService planAccessService;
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
        if (!refundPort.enabled()) return ineligible("REFUND_PROVIDER_UNAVAILABLE");
        LocalDateTime now = LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
        if ((subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED)
                || subscription.getServiceEndAt() == null
                || !now.isBefore(subscription.getServiceEndAt())) {
            return ineligible("SUBSCRIPTION_REFUND_NOT_ALLOWED");
        }
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(subscriptionId, RENEWAL_BLOCKERS)) {
            return ineligible("RENEWAL_IN_PROGRESS");
        }
        PaymentTransaction payment = paymentTransactionRepository
                .findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                        subscriptionId, PaymentTransactionStatus.PAID, PaymentOrigin.PG)
                .filter(candidate -> candidate.getPaidAt() != null)
                .filter(candidate -> candidate.getAmountKrw() != null && candidate.getAmountKrw() > 0)
                .orElse(null);
        if (payment == null) return ineligible("PAYMENT_STATE_CONFLICT");
        if (planAccessService.hasRefundDisqualifyingUse(subscriptionId, payment.getPaidAt())) {
            return ineligible("SUBSCRIPTION_USED");
        }
        return new SubscriptionRefundQuoteResponse(true, payment.getAmountKrw(), null);
    }

    private static SubscriptionRefundQuoteResponse ineligible(String reason) {
        return new SubscriptionRefundQuoteResponse(false, 0L, reason);
    }
}
