package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.OneTimePaymentConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import com.java.bukae.user.service.purchase.TopUpPurchaseTransactionService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TopUpPaymentConfirmationService {
    private static final String CURRENCY = "KRW";

    private final BillingProperties billingProperties;
    private final TopUpPurchaseTransactionService transactionService;
    private final TossPaymentsClient tossPaymentsClient;
    private final Clock applicationClock;

    public TossBillingAuthorizationConfirmResponse confirm(
            UUID userId, OneTimePaymentConfirmRequest request) {
        if (!billingProperties.tossEnabled()) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || request == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        LocalDateTime now = now();
        TopUpPurchaseTransactionService.OneTimeClaim claim = transactionService.claimBillingPayment(
                userId, request.checkoutSessionId(), request.orderId(), request.amount(), now);
        return switch (claim.outcome()) {
            case PAID -> response(claim.checkoutSessionId(), BillingCheckoutStatus.PAID,
                    claim.paymentTransactionId(), claim.grantedCredits());
            case FAILED -> response(claim.checkoutSessionId(), BillingCheckoutStatus.FAILED,
                    claim.paymentTransactionId(), 0L);
            case EXPIRED -> response(claim.checkoutSessionId(), BillingCheckoutStatus.EXPIRED,
                    claim.paymentTransactionId(), 0L);
            case REVIEW_REQUIRED -> response(claim.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED,
                    claim.paymentTransactionId(), 0L);
            case CLAIMED -> confirmProvider(userId, request, claim);
            case RECONCILE -> reconcile(userId, request);
        };
    }

    private TossBillingAuthorizationConfirmResponse confirmProvider(
            UUID userId,
            OneTimePaymentConfirmRequest request,
            TopUpPurchaseTransactionService.OneTimeClaim claim) {
        try {
            TossPaymentResponse payment = tossPaymentsClient.confirmPayment(
                    request.paymentKey(), request.orderId(), request.amount());
            return settle(userId, request, payment, claim);
        } catch (TossPaymentFailure failure) {
            if (failure.category() == TossPaymentFailure.Category.UNKNOWN) {
                return reconcile(userId, request);
            }
            transactionService.recordBillingTerminal(
                    userId, request.checkoutSessionId(), BillingCheckoutStatus.FAILED, failure.providerCode());
            return response(request.checkoutSessionId(), BillingCheckoutStatus.FAILED,
                    claim.paymentTransactionId(), 0L);
        }
    }

    private TossBillingAuthorizationConfirmResponse reconcile(
            UUID userId, OneTimePaymentConfirmRequest request) {
        TossPaymentResponse payment;
        try {
            payment = tossPaymentsClient.getPaymentByOrderId(request.orderId());
        } catch (TossPaymentFailure ignored) {
            return review(userId, request, "PAYMENT_RECONCILIATION_REQUIRED");
        }
        if (!isDone(payment, request)) {
            return review(userId, request, "PAYMENT_RECONCILIATION_REQUIRED");
        }
        TopUpPurchaseTransactionService.OneTimeSettlement settlement =
                transactionService.settleBillingPayment(
                        userId, request.checkoutSessionId(), request.orderId(), request.amount(), payment, now());
        return settlementResponse(settlement);
    }

    private TossBillingAuthorizationConfirmResponse settle(
            UUID userId,
            OneTimePaymentConfirmRequest request,
            TossPaymentResponse payment,
            TopUpPurchaseTransactionService.OneTimeClaim claim) {
        if (!isDirectDone(payment, request)) {
            return review(userId, request, "PAYMENT_RESPONSE_MISMATCH");
        }
        TopUpPurchaseTransactionService.OneTimeSettlement settlement =
                transactionService.settleBillingPayment(
                        userId, request.checkoutSessionId(), request.orderId(), request.amount(), payment, now());
        return settlementResponse(settlement);
    }

    private TossBillingAuthorizationConfirmResponse review(
            UUID userId, OneTimePaymentConfirmRequest request, String reason) {
        transactionService.recordBillingTerminal(
                userId, request.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED, reason);
        return response(request.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED, null, 0L);
    }

    private TossBillingAuthorizationConfirmResponse settlementResponse(
            TopUpPurchaseTransactionService.OneTimeSettlement settlement) {
        BillingCheckoutStatus status = settlement.outcome() == TopUpPurchaseTransactionService.OneTimeOutcome.PAID
                ? BillingCheckoutStatus.PAID : BillingCheckoutStatus.REVIEW_REQUIRED;
        return response(settlement.checkoutSessionId(), status,
                settlement.paymentTransactionId(), settlement.grantedCredits());
    }

    private static boolean isDone(TossPaymentResponse payment, OneTimePaymentConfirmRequest request) {
        return payment != null && "DONE".equals(payment.status())
                && payment.paymentKey() != null && !payment.paymentKey().isBlank()
                && request.orderId().equals(payment.orderId())
                && request.amount() == payment.totalAmount()
                && CURRENCY.equals(payment.currency());
    }

    private static boolean isDirectDone(TossPaymentResponse payment, OneTimePaymentConfirmRequest request) {
        return isDone(payment, request) && request.paymentKey().equals(payment.paymentKey());
    }

    private static TossBillingAuthorizationConfirmResponse response(
            UUID sessionId, BillingCheckoutStatus status, UUID transactionId, long grantedCredits) {
        return new TossBillingAuthorizationConfirmResponse(
                sessionId, status.name(), transactionId, null, grantedCredits);
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
