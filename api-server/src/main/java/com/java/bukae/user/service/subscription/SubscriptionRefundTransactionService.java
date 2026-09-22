package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class SubscriptionRefundTransactionService {
    private static final EnumSet<BillingRenewalAttemptStatus> RENEWAL_BLOCKERS = EnumSet.of(
            BillingRenewalAttemptStatus.PENDING, BillingRenewalAttemptStatus.PROCESSING,
            BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final PlanAccessService planAccessService;
    private final AccountLifecycleFence lifecycleFence;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final BillingNotificationService billingNotificationService;

    @Transactional
    public SubscriptionRefundPreparation prepare(UUID subscriptionId, LocalDateTime now) {
        return prepare(userId(subscriptionId), subscriptionId, now, null);
    }

    @Transactional
    public SubscriptionRefundPreparation prepare(UUID userId, UUID subscriptionId, LocalDateTime now) {
        return prepare(userId, subscriptionId, now, null);
    }

    @Transactional
    public SubscriptionRefundPreparation prepare(
            UUID userId, UUID subscriptionId, LocalDateTime now, Long expectedAmountKrw) {
        if (userId == null || subscriptionId == null || now == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        lifecycleFence.requireActiveForAccountMutation(userId);
        Subscription subscription = lockOwned(userId, subscriptionId);
        if (subscription.getStatus() == SubscriptionStatus.REFUNDED
                && subscription.getRefundAttemptId() != null && subscription.getRefundAmountKrw() != null) {
            requireExpectedAmount(expectedAmountKrw, subscription.getRefundAmountKrw());
            return preparation(subscription);
        }
        if ((subscription.getStatus() == SubscriptionStatus.REFUND_PENDING
                || subscription.getStatus() == SubscriptionStatus.REVIEW_REQUIRED)
                && subscription.getRefundAttemptId() != null) {
            requireExpectedAmount(expectedAmountKrw, subscription.getRefundAmountKrw());
            return preparation(subscription);
        }
        requireEligibleSubscription(subscription, now);
        if (renewalAttemptRepository.existsBySourceSubscriptionIdAndStatusIn(subscriptionId, RENEWAL_BLOCKERS)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        PaymentTransaction payment = lockPaidPayment(subscriptionId);
        requireExpectedAmount(expectedAmountKrw, payment.getAmountKrw());
        if (planAccessService.hasRefundDisqualifyingUse(subscriptionId, payment.getPaidAt())) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
        }
        UUID attemptId = UUID.randomUUID();
        subscription.prepareRefund(attemptId, payment.getAmountKrw(), now);
        return new SubscriptionRefundPreparation(
                subscriptionId, attemptId, payment.getAmountKrw(), SubscriptionRefundProviderStatus.PREPARED);
    }

    @Transactional
    public SubscriptionRefundPreparation markProviderCallStarted(UUID subscriptionId, UUID attemptId) {
        Subscription subscription = lockAttempt(subscriptionId, attemptId);
        subscription.markRefundProviderCallStarted();
        return preparation(subscription);
    }

    @Transactional
    public SubscriptionRefundPreparation recordProviderStatus(
            UUID subscriptionId, UUID attemptId,
            SubscriptionRefundProviderStatus providerStatus, String reason) {
        Subscription subscription = lockAttempt(subscriptionId, attemptId);
        subscription.recordRefundProviderStatus(providerStatus, reason);
        return preparation(subscription);
    }

    @Transactional(readOnly = true)
    public SubscriptionRefundPreparation reconciliation(UUID subscriptionId) {
        return reconciliation(userId(subscriptionId), subscriptionId);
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
        Subscription subscription = lockAttempt(subscriptionId, attemptId);
        if (subscription.getRefundProviderStatus() != SubscriptionRefundProviderStatus.SUCCEEDED) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (subscription.getStatus() == SubscriptionStatus.REFUNDED) {
            PaymentTransaction refunded = lockPayment(subscriptionId, PaymentTransactionStatus.REFUNDED);
            if (!refunded.getAmountKrw().equals(subscription.getRefundAmountKrw())) {
                throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
            }
            return subscription;
        }
        PaymentTransaction payment = lockPaidPayment(subscriptionId);
        if (!payment.getAmountKrw().equals(subscription.getRefundAmountKrw())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        payment.markRefunded(now);
        subscription.completeRefund(now);
        billingNotificationService.refundCompleted(
                subscription, payment.getPaymentTransactionId(), subscription.getRefundAmountKrw());
        return subscription;
    }

    @Transactional
    public Subscription compensate(UUID subscriptionId, UUID attemptId, LocalDateTime now) {
        return compensate(subscriptionId, attemptId, now, null);
    }

    @Transactional
    public Subscription compensate(UUID subscriptionId, UUID attemptId, LocalDateTime now, String reason) {
        Subscription subscription = lockAttempt(subscriptionId, attemptId);
        subscription.compensateRefund(reason);
        return subscription;
    }

    @Transactional
    public Subscription markReviewRequired(UUID subscriptionId, UUID attemptId, String reason) {
        Subscription subscription = lockAttempt(subscriptionId, attemptId);
        subscription.markRefundReviewRequired(reason);
        return subscription;
    }

    private Subscription lockAttempt(UUID subscriptionId, UUID attemptId) {
        UUID userId = userId(subscriptionId);
        lifecycleFence.lock(userId);
        Subscription subscription = lockOwned(userId, subscriptionId);
        if (attemptId == null || !attemptId.equals(subscription.getRefundAttemptId())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return subscription;
    }

    private Subscription lockOwned(UUID userId, UUID subscriptionId) {
        return subscriptionRepository.findByIdForUpdate(subscriptionId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private PaymentTransaction lockPaidPayment(UUID subscriptionId) {
        return lockPayment(subscriptionId, PaymentTransactionStatus.PAID);
    }

    private PaymentTransaction lockPayment(UUID subscriptionId, PaymentTransactionStatus status) {
        return paymentTransactionRepository
                .findBySubscriptionAndStatusAndOriginForUpdate(
                        subscriptionId, status, PaymentOrigin.PG,
                        org.springframework.data.domain.PageRequest.of(0, 1)).stream().findFirst()
                .filter(payment -> payment.getPaidAt() != null)
                .filter(payment -> payment.getAmountKrw() != null && payment.getAmountKrw() > 0)
                .filter(payment -> payment.getPaymentReference() != null && !payment.getPaymentReference().isBlank())
                .filter(payment -> payment.getProviderOrderId() != null && !payment.getProviderOrderId().isBlank())
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
    }

    private static void requireEligibleSubscription(Subscription subscription, LocalDateTime now) {
        if ((subscription.getStatus() != SubscriptionStatus.ACTIVE
                && subscription.getStatus() != SubscriptionStatus.CANCEL_SCHEDULED)
                || subscription.getServiceEndAt() == null
                || !now.isBefore(subscription.getServiceEndAt())) {
            throw new BusinessException(ErrorCode.SUBSCRIPTION_REFUND_NOT_ALLOWED);
        }
    }

    private UUID userId(UUID subscriptionId) {
        if (subscriptionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        return subscriptionRepository.findUserIdBySubscriptionId(subscriptionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
    }

    private static SubscriptionRefundPreparation preparation(Subscription subscription) {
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
