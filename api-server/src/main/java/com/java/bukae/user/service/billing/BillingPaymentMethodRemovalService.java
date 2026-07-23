package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.EnumSet;
import java.util.UUID;

@Service
public class BillingPaymentMethodRemovalService {
    private static final String PROVIDER = "TOSS";
    private static final EnumSet<SubscriptionStatus> SUBSCRIPTION_BLOCKERS = EnumSet.of(
            SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED,
            SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);
    private static final EnumSet<BillingCheckoutStatus> CHECKOUT_BLOCKERS = EnumSet.of(
            BillingCheckoutStatus.CREATED, BillingCheckoutStatus.AUTHENTICATED,
            BillingCheckoutStatus.CONFIRMING, BillingCheckoutStatus.REVIEW_REQUIRED);
    private static final EnumSet<PaymentTransactionStatus> PAYMENT_BLOCKERS = EnumSet.of(
            PaymentTransactionStatus.CREATED, PaymentTransactionStatus.REFUND_PENDING,
            PaymentTransactionStatus.REVIEW_REQUIRED);
    private static final EnumSet<com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus> RENEWAL_BLOCKERS =
            EnumSet.of(com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus.PENDING,
                    com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus.PROCESSING,
                    com.java.bukae.user.entity.billing.BillingRenewalAttemptStatus.REVIEW_REQUIRED);

    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final BillingCheckoutSessionRepository checkoutSessionRepository;
    private final BillingRenewalAttemptRepository renewalAttemptRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final BillingKeyCipher billingKeyCipher;
    private final TossPaymentsClient tossPaymentsClient;
    private final AccountLifecycleFence lifecycleFence;
    private final Clock applicationClock;
    private final TransactionTemplate transactionTemplate;

    public BillingPaymentMethodRemovalService(
            BillingPaymentMethodRepository paymentMethodRepository,
            SubscriptionRepository subscriptionRepository,
            BillingCheckoutSessionRepository checkoutSessionRepository,
            BillingRenewalAttemptRepository renewalAttemptRepository,
            PaymentTransactionRepository paymentTransactionRepository,
            BillingKeyCipher billingKeyCipher,
            TossPaymentsClient tossPaymentsClient,
            AccountLifecycleFence lifecycleFence,
            Clock applicationClock,
            PlatformTransactionManager transactionManager) {
        this.paymentMethodRepository = paymentMethodRepository;
        this.subscriptionRepository = subscriptionRepository;
        this.checkoutSessionRepository = checkoutSessionRepository;
        this.renewalAttemptRepository = renewalAttemptRepository;
        this.paymentTransactionRepository = paymentTransactionRepository;
        this.billingKeyCipher = billingKeyCipher;
        this.tossPaymentsClient = tossPaymentsClient;
        this.lifecycleFence = lifecycleFence;
        this.applicationClock = applicationClock;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    public RemovalResult remove(UUID userId, UUID paymentMethodId) {
        RemovalClaim claim = transactionTemplate.execute(status -> claim(userId, paymentMethodId));
        if (claim == null) return new RemovalResult(paymentMethodId, "DELETED", true, null);
        if (claim.billingKey() == null || claim.billingKey().isBlank()) {
            return new RemovalResult(paymentMethodId, "REVIEW_REQUIRED", true,
                    "BILLING_KEY_UNAVAILABLE");
        }
        try {
            tossPaymentsClient.deleteBillingKey(claim.billingKey());
        } catch (TossPaymentFailure failure) {
            return disableAfterFailure(claim,
                    failure.category() == TossPaymentFailure.Category.UNKNOWN
                            ? "BILLING_KEY_DELETE_REVIEW_REQUIRED" : "BILLING_KEY_DELETE_REJECTED");
        } catch (RuntimeException failure) {
            return disableAfterFailure(claim, "BILLING_KEY_DELETE_REVIEW_REQUIRED");
        }
        return transactionTemplate.execute(status -> {
            lifecycleFence.lock(userId);
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(paymentMethodId)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            if (!userId.equals(method.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
            method.delete(now());
            return new RemovalResult(paymentMethodId, "DELETED", true, null);
        });
    }

    private RemovalResult disableAfterFailure(RemovalClaim claim, String reason) {
        return transactionTemplate.execute(status -> {
            lifecycleFence.lock(claim.userId());
            BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(claim.paymentMethodId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
            if (!claim.userId().equals(method.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
            if (method.isActive()) method.disable(now());
            return new RemovalResult(claim.paymentMethodId(), "REVIEW_REQUIRED", true, reason);
        });
    }

    private RemovalClaim claim(UUID userId, UUID paymentMethodId) {
        if (userId == null || paymentMethodId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        lifecycleFence.lockActive(userId);
        BillingPaymentMethod method = paymentMethodRepository.findByIdForUpdate(paymentMethodId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(method.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
        if ("DELETED".equals(method.getStatus())) return null;
        if (!PROVIDER.equalsIgnoreCase(method.getProvider())) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (subscriptionRepository.existsByUserIdAndStatusIn(userId, SUBSCRIPTION_BLOCKERS)
                || checkoutSessionRepository.existsByUserIdAndStatusIn(userId, CHECKOUT_BLOCKERS)
                || renewalAttemptRepository.existsByPaymentMethodIdAndStatusIn(paymentMethodId, RENEWAL_BLOCKERS)
                || paymentTransactionRepository.existsByUserIdAndStatusIn(userId, PAYMENT_BLOCKERS)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        final String billingKey;
        try {
            billingKey = billingKeyCipher.decrypt(method.getBillingKeyCiphertext());
        } catch (RuntimeException failure) {
            if (method.isActive()) method.disable(now());
            return new RemovalClaim(userId, paymentMethodId, null);
        }
        if (billingKey == null || billingKey.isBlank()) {
            if (method.isActive()) method.disable(now());
            return new RemovalClaim(userId, paymentMethodId, null);
        }
        // Revoke locally before the provider call. This fences renewal/checkout
        // workers during the external DELETE window and remains fail-safe if
        // provider outcome is indeterminate.
        if (method.isActive()) method.disable(now());
        return new RemovalClaim(userId, paymentMethodId, billingKey);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private record RemovalClaim(UUID userId, UUID paymentMethodId, String billingKey) { }

    public record RemovalResult(UUID paymentMethodId, String status,
                                boolean reRegistrationRequired, String reviewReason) { }
}
