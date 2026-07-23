package com.java.bukae.user.service.billing;

import com.fasterxml.jackson.databind.JsonNode;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import com.java.bukae.user.service.purchase.TopUpPurchaseTransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

/**
 * Reconciles a durable event against Toss. The webhook body is only a lookup hint;
 * local settlement consumes the provider query response.
 */
@Service
@RequiredArgsConstructor
public class TossPaymentReconciliationService {
    private static final String CURRENCY = "KRW";
    private static final String DONE = "DONE";
    private static final String BILLING_DELETED = "BILLING_DELETED";
    private static final String PAYMENT_STATUS_CHANGED = "PAYMENT_STATUS_CHANGED";

    private final TossWebhookIngestionService ingestionService;
    private final TossPaymentsClient tossPaymentsClient;
    private final BillingCheckoutSessionRepository checkoutSessionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final TopUpPurchaseTransactionService topUpTransactionService;
    private final Clock applicationClock;

    public void markFailed(UUID eventId) {
        ingestionService.markFailed(eventId, "RECONCILIATION_RUNTIME_FAILURE");
    }

    public void reconcile(UUID eventId) {
        TossWebhookIngestionService.EventClaim claim = ingestionService.claimForProcessing(eventId);
        if (claim == null) return;

        if (!TossWebhookIngestionService.DOCUMENTED_EVENTS.contains(claim.eventType())) {
            ingestionService.markProcessed(eventId);
            return;
        }
        if (BILLING_DELETED.equals(claim.eventType())) {
            // billing_payment_methods has no safe billing-key fingerprint mapping. Keep it for manual review.
            ingestionService.markReviewRequired(eventId, "BILLING_DELETED_MANUAL_RECONCILIATION");
            return;
        }
        reconcilePaymentStatus(eventId, claim);
    }

    private void reconcilePaymentStatus(UUID eventId, TossWebhookIngestionService.EventClaim claim) {
        if (!PAYMENT_STATUS_CHANGED.equals(claim.eventType())) {
            ingestionService.markProcessed(eventId);
            return;
        }
        TossPaymentResponse payment;
        try {
            payment = queryProvider(claim);
        } catch (TossPaymentFailure failure) {
            ingestionService.markReviewRequired(eventId, "TOSS_QUERY_" + failure.providerCode());
            return;
        }
        BillingCheckoutSession session = findSession(claim, payment);
        if (session == null) {
            ingestionService.markReviewRequired(eventId, "CHECKOUT_NOT_FOUND");
            return;
        }
        if (!matchesProvider(session, claim, payment)) {
            reviewCurrentSession(eventId, session, "PAYMENT_RESPONSE_MISMATCH");
            return;
        }
        if (isCancellation(payment.status())) {
            // Refund adapter is a later slice; never infer a refund from a webhook alone.
            reviewCurrentSession(eventId, session, "PROVIDER_CANCELLATION_REQUIRES_REFUND_RECONCILIATION");
            return;
        }
        if (!DONE.equals(payment.status())) {
            ingestionService.markProcessed(eventId);
            return;
        }
        PaymentTransaction existing = paymentTransactionRepository
                .findByProviderOrderId(session.getProviderOrderId()).orElse(null);
        if (existing != null && !matchesSession(existing, session)) {
            // Never mutate a transaction belonging to another owner/order/product.
            reviewCurrentSession(eventId, session, "PAYMENT_TRANSACTION_MISMATCH");
            return;
        }
        if (existing != null && (existing.getStatus() == PaymentTransactionStatus.FAILED
                || existing.getStatus() == PaymentTransactionStatus.REVIEW_REQUIRED)) {
            reviewCurrentSession(eventId, session, "PAYMENT_TRANSACTION_TERMINAL");
            return;
        }
        try {
            if (session.getProductCode() == BillingProductCode.TOP_UP_7000) {
                TopUpPurchaseTransactionService.OneTimeClaim claimResult = topUpTransactionService.claimBillingPayment(
                        session.getUserId(), session.getCheckoutSessionId(), session.getProviderOrderId(),
                        session.getAmountKrw(), now());
                if (claimResult.outcome() == TopUpPurchaseTransactionService.OneTimeOutcome.PAID) {
                    ingestionService.markProcessed(eventId);
                    return;
                }
                if (claimResult.outcome() != TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED
                        && claimResult.outcome() != TopUpPurchaseTransactionService.OneTimeOutcome.RECONCILE) {
                    reviewCurrentSession(eventId, session, "TOP_UP_CLAIM_" + claimResult.outcome().name());
                    return;
                }
                TopUpPurchaseTransactionService.OneTimeSettlement result = topUpTransactionService.settleBillingPayment(
                        session.getUserId(), session.getCheckoutSessionId(), session.getProviderOrderId(),
                        session.getAmountKrw(), payment, now());
                if (result.outcome() == TopUpPurchaseTransactionService.OneTimeOutcome.PAID) {
                    ingestionService.markProcessed(eventId);
                } else {
                    reviewCurrentSession(eventId, session, "TOP_UP_RECONCILIATION_REVIEW_REQUIRED");
                }
                return;
            }
            // Automatic billing success is authoritative only from the synchronous charge response/GET
            // and the renewal service. A generic webhook must never create subscription entitlement.
            ingestionService.markProcessed(eventId);
        } catch (RuntimeException failure) {
            reviewCurrentSession(eventId, session, "LOCAL_RECONCILIATION_FAILED");
        }
    }

    private TossPaymentResponse queryProvider(TossWebhookIngestionService.EventClaim claim) {
        if (claim.orderId() != null && !claim.orderId().isBlank()) {
            return tossPaymentsClient.getPaymentByOrderId(claim.orderId());
        }
        if (claim.paymentKey() != null && !claim.paymentKey().isBlank()) {
            return tossPaymentsClient.getPayment(claim.paymentKey());
        }
        throw new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "MISSING_PAYMENT_REFERENCE", 0);
    }

    private BillingCheckoutSession findSession(TossWebhookIngestionService.EventClaim claim,
                                                TossPaymentResponse payment) {
        String orderId = claim.orderId() != null ? claim.orderId() : payment.orderId();
        if (orderId == null || orderId.isBlank()) return null;
        return checkoutSessionRepository.findByProviderOrderId(orderId).orElse(null);
    }

    private boolean matchesProvider(BillingCheckoutSession session,
                                    TossWebhookIngestionService.EventClaim claim,
                                    TossPaymentResponse payment) {
        return "TOSS".equals(session.getProvider())
                && session.getProviderOrderId().equals(payment.orderId())
                && (claim.orderId() == null || claim.orderId().equals(payment.orderId()))
                && (claim.paymentKey() == null || claim.paymentKey().equals(payment.paymentKey()))
                && session.getAmountKrw() == payment.totalAmount()
                && CURRENCY.equals(payment.currency());
    }

    private boolean matchesSession(PaymentTransaction transaction, BillingCheckoutSession session) {
        return session.getUserId().equals(transaction.getUserId())
                && session.getProductCode() == transaction.getProductCode()
                && session.getAmountKrw().equals(transaction.getAmountKrw())
                && session.getCurrency().equals(transaction.getCurrency())
                && session.getProviderOrderId().equals(transaction.getProviderOrderId());
    }

    private void reviewCurrentSession(UUID eventId, BillingCheckoutSession session, String reason) {
        ingestionService.markSessionReviewRequired(session.getCheckoutSessionId(), reason);
        ingestionService.markReviewRequired(eventId, reason);
    }

    private static boolean isCancellation(String status) {
        return status != null && (status.equals("CANCELED") || status.equals("PARTIAL_CANCELED"));
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(),
                com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE);
    }
}
