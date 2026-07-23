package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingPaymentMethod;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingPaymentMethodRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.BillingKeyCipher;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import java.util.EnumSet;

@Service
@RequiredArgsConstructor
public class TossSubscriptionChargeTransactionService {
    private static final String PROVIDER = "TOSS";
    private static final String CURRENCY = "KRW";
    private static final EnumSet<SubscriptionStatus> ACTIVE_STATUSES = EnumSet.of(
            SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED,
            SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);

    private final BillingCheckoutSessionRepository sessionRepository;
    private final BillingPaymentMethodRepository paymentMethodRepository;
    private final PaymentTransactionRepository transactionRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final BillingKeyCipher billingKeyCipher;
    private final CreditPolicyCatalogV1 catalog;
    private final AccountLifecycleFence lifecycleFence;
    private final Clock applicationClock;

    @Transactional
    public Claim claim(UUID userId, UUID sessionId, String customerKey) {
        requireIds(userId, sessionId);
        lifecycleFence.lockActive(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        if (!validSession(session, customerKey)) {
            return review(session, null, "CHECKOUT_STATE_MISMATCH");
        }

        transactionRepository.lockIdempotencyKey(session.getProviderOrderId());
        PaymentTransaction transaction = transactionRepository.findByProviderOrderIdForUpdate(
                        session.getProviderOrderId())
                .or(() -> transactionRepository.findByIdempotencyKeyForUpdate(session.getProviderOrderId()))
                .orElseGet(() -> transactionRepository.save(newTransaction(userId, session)));
        if (!matchesSession(transaction, session)) {
            return reviewSessionOnly(session, "PAYMENT_TRANSACTION_MISMATCH");
        }
        if (transaction.getStatus() == PaymentTransactionStatus.PAID) {
            return new Claim(ClaimOutcome.PAID, session.getCheckoutSessionId(), session.getCustomerKey(), session.getProviderOrderId(),
                    session.getAmountKrw(), session.getCurrency(), session.getProductCode(), null,
                    transaction.getPaymentTransactionId(), transaction.getSubscriptionId(),
                    catalog.credits(session.getProductCode()));
        }
        if (transaction.getStatus() == PaymentTransactionStatus.FAILED
                || transaction.getStatus() == PaymentTransactionStatus.REVIEW_REQUIRED) {
            return review(session, transaction, "PAYMENT_TRANSACTION_TERMINAL");
        }
        BillingPaymentMethod linked = paymentMethodRepository.findByCheckoutSessionIdForUpdate(sessionId)
                .orElse(null);
        if (session.getStatus() == BillingCheckoutStatus.CONFIRMING) {
            if (linked == null || !linked.isActive() || !PROVIDER.equals(linked.getProvider())
                    || !userId.equals(linked.getUserId()) || !sessionId.equals(linked.getCheckoutSessionId())
                    || !session.getCustomerKey().equals(linked.getCustomerKey())) {
                return review(session, transaction, "BILLING_AUTH_UNCERTAIN");
            }
            return new Claim(ClaimOutcome.RECONCILE, session.getCheckoutSessionId(), session.getCustomerKey(), session.getProviderOrderId(),
                    session.getAmountKrw(), session.getCurrency(), session.getProductCode(), null,
                    transaction.getPaymentTransactionId(), transaction.getSubscriptionId(), 0L);
        }
        if (expired(session)) {
            return review(session, transaction, "CHECKOUT_EXPIRED");
        }
        if (subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)) {
            return review(session, transaction, "ACTIVE_SUBSCRIPTION_EXISTS");
        }
        if (sessionRepository.existsByUserIdAndStatusAndCheckoutSessionIdNot(
                userId, BillingCheckoutStatus.CONFIRMING, sessionId)) {
            return review(session, transaction, "OTHER_CONFIRMING_CHECKOUT");
        }
        if (session.getStatus() != BillingCheckoutStatus.AUTHENTICATED || linked == null
                || !linked.isActive() || !PROVIDER.equals(linked.getProvider())
                || !userId.equals(linked.getUserId()) || !sessionId.equals(linked.getCheckoutSessionId())
                || !session.getCustomerKey().equals(linked.getCustomerKey())) {
            return review(session, transaction, "BILLING_METHOD_MISMATCH");
        }

        final String billingKey;
        try {
            billingKey = billingKeyCipher.decrypt(linked.getBillingKeyCiphertext());
        } catch (RuntimeException failure) {
            return review(session, transaction, "BILLING_KEY_UNAVAILABLE");
        }
        if (billingKey == null || billingKey.isBlank()) {
            return review(session, transaction, "BILLING_KEY_UNAVAILABLE");
        }
        session.beginConfirm();
        return new Claim(ClaimOutcome.CLAIMED, session.getCheckoutSessionId(), session.getCustomerKey(), session.getProviderOrderId(),
                session.getAmountKrw(), session.getCurrency(), session.getProductCode(), billingKey,
                transaction.getPaymentTransactionId(), transaction.getSubscriptionId(), 0L);
    }

    @Transactional
    public void disablePaymentMethod(UUID userId, UUID sessionId) {
        lifecycleFence.lock(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        BillingPaymentMethod method = paymentMethodRepository.findByCheckoutSessionIdForUpdate(sessionId)
                .orElse(null);
        if (method != null && userId.equals(method.getUserId()) && sessionId.equals(method.getCheckoutSessionId())) {
            method.disable(now());
        }
    }

    @Transactional
    public void recordTerminal(UUID userId, UUID sessionId, BillingCheckoutStatus target, String reason) {
        lifecycleFence.lock(userId);
        BillingCheckoutSession session = lockSession(userId, sessionId);
        transactionRepository.lockIdempotencyKey(session.getProviderOrderId());
        PaymentTransaction transaction = transactionRepository.findByProviderOrderIdForUpdate(
                        session.getProviderOrderId())
                .or(() -> transactionRepository.findByIdempotencyKeyForUpdate(session.getProviderOrderId()))
                .orElse(null);
        if (target == BillingCheckoutStatus.FAILED) {
            if (session.getStatus() != BillingCheckoutStatus.PAID) session.markFailed(reason);
            if (transaction != null) transaction.markFailed(reason, now());
        } else {
            if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
            if (transaction != null) transaction.markReviewRequired(reason, now());
        }
    }

    private BillingCheckoutSession lockSession(UUID userId, UUID sessionId) {
        BillingCheckoutSession session = sessionRepository.findByIdForUpdate(sessionId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        if (!userId.equals(session.getUserId())) throw new BusinessException(ErrorCode.NOT_FOUND);
        return session;
    }

    private static boolean validSession(BillingCheckoutSession session, String customerKey) {
        return session.getFlow() == BillingFlow.BILLING_AUTH && PROVIDER.equals(session.getProvider())
                && session.getProductCode() != BillingProductCode.TOP_UP_7000
                && CURRENCY.equals(session.getCurrency()) && customerKey != null
                && customerKey.equals(session.getCustomerKey()) && session.getProviderOrderId() != null;
    }

    private boolean expired(BillingCheckoutSession session) {
        return session.getExpiresAt() == null || !session.getExpiresAt().isAfter(now());
    }

    private PaymentTransaction newTransaction(UUID userId, BillingCheckoutSession session) {
        return transactionRepository.save(PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(userId)
                .productCode(session.getProductCode())
                .status(PaymentTransactionStatus.CREATED)
                .paymentOrigin(PaymentOrigin.PG)
                .amountKrw(session.getAmountKrw())
                .currency(session.getCurrency())
                .idempotencyKey(session.getProviderOrderId())
                .providerOrderId(session.getProviderOrderId())
                .statusChangedAt(now())
                .build());
    }

    private static boolean matchesSession(PaymentTransaction transaction, BillingCheckoutSession session) {
        return session.getUserId().equals(transaction.getUserId())
                && session.getProductCode() == transaction.getProductCode()
                && session.getAmountKrw().equals(transaction.getAmountKrw())
                && session.getCurrency().equals(transaction.getCurrency())
                && session.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private Claim review(BillingCheckoutSession session, PaymentTransaction transaction, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        if (transaction != null) transaction.markReviewRequired(reason, now());
        return new Claim(ClaimOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(), session.getCustomerKey(), session.getProviderOrderId(),
                session.getAmountKrw(), session.getCurrency(), session.getProductCode(), null,
                transaction == null ? null : transaction.getPaymentTransactionId(),
                transaction == null ? null : transaction.getSubscriptionId(), 0L);
    }

    private Claim reviewSessionOnly(BillingCheckoutSession session, String reason) {
        if (session.getStatus() != BillingCheckoutStatus.PAID) session.markReviewRequired(reason);
        return new Claim(ClaimOutcome.REVIEW_REQUIRED, session.getCheckoutSessionId(), session.getCustomerKey(),
                session.getProviderOrderId(), session.getAmountKrw(), session.getCurrency(),
                session.getProductCode(), null, null, null, 0L);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private static void requireIds(UUID userId, UUID sessionId) {
        if (userId == null || sessionId == null) throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
    }

    public enum ClaimOutcome { CLAIMED, RECONCILE, PAID, REVIEW_REQUIRED }

    public record Claim(ClaimOutcome outcome, UUID checkoutSessionId, String customerKey, String orderId, Long amountKrw,
                        String currency, BillingProductCode productCode, String billingKey,
                        UUID paymentTransactionId, UUID subscriptionId, long grantedCredits) { }
}
