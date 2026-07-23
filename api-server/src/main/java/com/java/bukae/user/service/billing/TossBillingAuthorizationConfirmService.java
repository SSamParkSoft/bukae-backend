package com.java.bukae.user.service.billing;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TossBillingAuthorizationConfirmService {
    private static final String CURRENCY = "KRW";
    private static final String DONE = "DONE";

    private final BillingProperties billingProperties;
    private final BillingAuthorizationService authorizationService;
    private final TossSubscriptionChargeTransactionService chargeService;
    private final TossPaymentsClient tossClient;
    private final TossSubscriptionSettlementTransactionService settlementService;

    public TossBillingAuthorizationConfirmResponse confirm(
            UUID userId, TossBillingAuthorizationConfirmRequest request) {
        if (!billingProperties.tossEnabled()) {
            throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        }
        if (userId == null || request == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }

        BillingAuthorizationService.AuthorizationResult authorization = authorizationService.authorize(
                userId, request.checkoutSessionId(), request.authKey(), request.customerKey());
        if (authorization.status() == BillingCheckoutStatus.FAILED
                || authorization.status() == BillingCheckoutStatus.REVIEW_REQUIRED) {
            return response(request.checkoutSessionId(), authorization.status(), null, null, 0L);
        }

        TossSubscriptionChargeTransactionService.Claim claim = chargeService.claim(
                userId, request.checkoutSessionId(), request.customerKey());
        return switch (claim.outcome()) {
            case PAID -> response(claim.checkoutSessionId(), BillingCheckoutStatus.PAID,
                    claim.paymentTransactionId(), claim.subscriptionId(), claim.grantedCredits());
            case REVIEW_REQUIRED -> response(claim.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED,
                    claim.paymentTransactionId(), claim.subscriptionId(), 0L);
            case RECONCILE -> reconcile(userId, claim);
            case CLAIMED -> charge(userId, claim);
        };
    }

    private TossBillingAuthorizationConfirmResponse charge(
            UUID userId, TossSubscriptionChargeTransactionService.Claim claim) {
        try {
            TossPaymentResponse payment = tossClient.chargeBilling(
                    claim.billingKey(), claim.customerKey(), claim.orderId(), orderName(claim.productCode()),
                    claim.amountKrw());
            if (!validDone(payment, claim)) {
                return review(userId, claim, "PAYMENT_RESPONSE_MISMATCH");
            }
            return settle(userId, claim, payment);
        } catch (TossPaymentFailure failure) {
            if (failure.category() != TossPaymentFailure.Category.UNKNOWN) {
                try {
                    chargeService.disablePaymentMethod(userId, claim.checkoutSessionId());
                } catch (RuntimeException ignored) {
                    // Provider compensation and reconciliation remain authoritative if local disable races withdrawal.
                }
                try {
                    tossClient.deleteBillingKey(claim.billingKey());
                    chargeService.recordTerminal(userId, claim.checkoutSessionId(), BillingCheckoutStatus.FAILED,
                            failure.providerCode());
                    return response(claim.checkoutSessionId(), BillingCheckoutStatus.FAILED,
                            claim.paymentTransactionId(), null, 0L);
                } catch (RuntimeException compensationFailure) {
                    return reconcile(userId, claim);
                }
            }
            return reconcile(userId, claim);
        }
    }

    private TossBillingAuthorizationConfirmResponse reconcile(
            UUID userId, TossSubscriptionChargeTransactionService.Claim claim) {
        TossPaymentResponse payment;
        try {
            payment = tossClient.getPaymentByOrderId(claim.orderId());
        } catch (TossPaymentFailure ignored) {
            return review(userId, claim, "PAYMENT_RECONCILIATION_REQUIRED");
        }
        if (!validDone(payment, claim)) {
            return review(userId, claim, "PAYMENT_RECONCILIATION_REQUIRED");
        }
        return settle(userId, claim, payment);
    }

    private TossBillingAuthorizationConfirmResponse settle(
            UUID userId, TossSubscriptionChargeTransactionService.Claim claim,
            TossPaymentResponse payment) {
        Instant approvedAt = parseApprovedAt(payment.approvedAt());
        if (approvedAt == null) return review(userId, claim, "PAYMENT_RESPONSE_MISMATCH");
        TossSubscriptionSettlementTransactionService.SettlementResult result;
        try {
            result = settlementService.settle(userId, claim.checkoutSessionId(), new ApprovedPayment(
                    payment.paymentKey(), payment.orderId(), payment.totalAmount(), payment.currency(),
                    payment.receiptUrl(), approvedAt));
        } catch (RuntimeException settlementFailure) {
            return review(userId, claim, "SETTLEMENT_REVIEW_REQUIRED");
        }
        return switch (result.status()) {
            case PAID -> response(claim.checkoutSessionId(), BillingCheckoutStatus.PAID,
                    result.paymentTransactionId(), result.subscriptionId(), result.grantedCredits());
            case REVIEW_REQUIRED -> response(claim.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED,
                    result.paymentTransactionId(), result.subscriptionId(), 0L);
        };
    }

    private TossBillingAuthorizationConfirmResponse review(
            UUID userId, TossSubscriptionChargeTransactionService.Claim claim, String reason) {
        chargeService.recordTerminal(userId, claim.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED, reason);
        return response(claim.checkoutSessionId(), BillingCheckoutStatus.REVIEW_REQUIRED,
                claim.paymentTransactionId(), claim.subscriptionId(), 0L);
    }

    private boolean validDone(TossPaymentResponse payment,
                              TossSubscriptionChargeTransactionService.Claim claim) {
        return payment != null && DONE.equals(payment.status())
                && claim.orderId().equals(payment.orderId())
                && claim.amountKrw() == payment.totalAmount()
                && CURRENCY.equals(payment.currency())
                && payment.paymentKey() != null && !payment.paymentKey().isBlank();
    }

    private static Instant parseApprovedAt(String value) {
        if (value == null || value.isBlank()) return null;
        try {
            return OffsetDateTime.parse(value).toInstant();
        } catch (DateTimeParseException ignored) {
            try {
                return Instant.parse(value);
            } catch (DateTimeParseException ignoredAgain) {
                return null;
            }
        }
    }

    private static String orderName(BillingProductCode productCode) {
        return productCode == BillingProductCode.PRO_MONTHLY ? "Bukae Pro 월간" : "Bukae Pro 6개월";
    }

    private static TossBillingAuthorizationConfirmResponse response(
            UUID sessionId, BillingCheckoutStatus status, UUID paymentTransactionId,
            UUID subscriptionId, long grantedCredits) {
        String publicStatus = status == BillingCheckoutStatus.PAID ? DONE : status.name();
        return new TossBillingAuthorizationConfirmResponse(
                sessionId, publicStatus, paymentTransactionId, subscriptionId, grantedCredits);
    }
}
