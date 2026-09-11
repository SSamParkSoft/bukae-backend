package com.java.bukae.user.service.purchase;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.purchase.TopUpRefundProviderStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.service.payment.TopUpRefundPort;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TopUpRefundApplicationService {
    private final PaymentTransactionRepository transactions;
    private final TopUpRefundQuoteService quoteService;
    private final TopUpPurchaseTransactionService transactionService;
    private final TopUpRefundPort refundPort;
    private final Clock clock;

    public TopUpPurchase requestRefund(UUID userId, UUID paymentTransactionId, long expectedAmountKrw) {
        if (userId == null || paymentTransactionId == null || expectedAmountKrw <= 0) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
        PaymentTransaction payment = transactions.findByPaymentTransactionIdAndUserId(paymentTransactionId, userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND));
        TopUpPurchase purchase = purchase(payment, userId);
        if ((purchase.getStatus() == TopUpPurchaseStatus.REFUND_PENDING
                || purchase.getStatus() == TopUpPurchaseStatus.REVIEW_REQUIRED)
                && !quoteService.validRefundProvenance(userId, payment, purchase)) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        if (purchase.getPriceKrw() != expectedAmountKrw) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        if (purchase.getStatus() == TopUpPurchaseStatus.REFUNDED) return purchase;
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) {
            var quote = quoteService.quote(userId, paymentTransactionId);
            if (!quote.eligible()) throw ineligible(quote.reason());
        }
        if (!refundPort.enabled()) throw new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
        TopUpRefundPreparation preparation;
        try {
            preparation = transactionService.prepareRefund(
                    purchase.getPurchaseId(), purchase.getPaymentReference(), now());
        } catch (BusinessException failure) {
            throw failure;
        }
        if (preparation.providerStatus() == null) {
            transactionService.recordRefundProviderStatus(purchase.getPurchaseId(), purchase.getPaymentReference(),
                    purchase.getRefundAttemptId(),
                    TopUpRefundProviderStatus.UNKNOWN, "TOP_UP_REFUND_LEGACY_ATTEMPT");
            return purchase;
        }
        if (preparation.providerStatus() == TopUpRefundProviderStatus.PREPARED) {
            preparation = transactionService.markRefundProviderCallStarted(
                    purchase.getPurchaseId(), purchase.getPaymentReference());
            if (!preparation.providerCallClaimed()) {
                return reconcile(purchase, preparation);
            }
            RefundOutcome outcome = refundPort.refund(purchase.getPaymentReference(), preparation.priceKrw(), preparation.attemptId());
            preparation = transactionService.recordRefundProviderStatus(
                    purchase.getPurchaseId(), purchase.getPaymentReference(), preparation.attemptId(),
                    providerStatus(outcome),
                    "TOP_UP_REFUND_PROVIDER_" + outcome.name());
        } else if (preparation.providerStatus() == TopUpRefundProviderStatus.CALL_STARTED
                || preparation.providerStatus() == TopUpRefundProviderStatus.UNKNOWN) {
            return reconcile(purchase, preparation);
        }
        return resolve(purchase, preparation);
    }

    /** Reconciles an already-recorded attempt without starting a new provider refund. */
    public void reconcileIfPending(UUID userId, UUID paymentTransactionId) {
        if (!refundPort.enabled() || userId == null || paymentTransactionId == null) return;
        PaymentTransaction payment = transactions.findByPaymentTransactionIdAndUserId(paymentTransactionId, userId).orElse(null);
        if (payment == null || payment.getProductCode() == null
                || !payment.getProductCode().isTopUpProduct() || payment.getTopUpPurchaseId() == null) return;
        TopUpPurchase purchase = transactionService.findOwnedPurchase(userId, payment.getTopUpPurchaseId());
        if (!validLink(payment, purchase)) return;
        if (!quoteService.validRefundProvenance(userId, payment, purchase)) return;
        if (purchase.getStatus() != TopUpPurchaseStatus.REFUND_PENDING
                && purchase.getStatus() != TopUpPurchaseStatus.REVIEW_REQUIRED) return;
        TopUpRefundProviderStatus state = purchase.getRefundProviderStatus();
        if (state == null || state == TopUpRefundProviderStatus.PREPARED) return;
        TopUpRefundPreparation preparation = new TopUpRefundPreparation(
                null, purchase.getRefundAttemptId(), purchase.getPriceKrw(), state, false);
        try {
            if (state == TopUpRefundProviderStatus.CALL_STARTED || state == TopUpRefundProviderStatus.UNKNOWN) {
                RefundOutcome outcome = refundPort.status(purchase.getPaymentReference(), purchase.getPriceKrw(), purchase.getRefundAttemptId());
                preparation = transactionService.recordRefundProviderStatus(
                        purchase.getPurchaseId(), purchase.getPaymentReference(), preparation.attemptId(),
                        providerStatus(outcome),
                        "TOP_UP_REFUND_RECONCILED_" + outcome.name());
            }
            if (preparation.providerStatus() == TopUpRefundProviderStatus.SUCCEEDED) {
                transactionService.completeRefund(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), now());
            } else if (preparation.providerStatus() == TopUpRefundProviderStatus.FAILED) {
                transactionService.compensateRefund(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), now());
            }
        } catch (RuntimeException ignored) {
            // Keep REVIEW_REQUIRED/hold state for a later authoritative retry.
        }
    }

    private TopUpPurchase reconcile(TopUpPurchase purchase, TopUpRefundPreparation preparation) {
        RefundOutcome outcome = refundPort.status(purchase.getPaymentReference(), preparation.priceKrw(), preparation.attemptId());
        TopUpRefundPreparation recorded = transactionService.recordRefundProviderStatus(
                purchase.getPurchaseId(), purchase.getPaymentReference(), preparation.attemptId(),
                providerStatus(outcome),
                "TOP_UP_REFUND_RECONCILED_" + outcome.name());
        return resolve(purchase, recorded);
    }

    private TopUpPurchase resolve(TopUpPurchase purchase, TopUpRefundPreparation preparation) {
        if (preparation.providerStatus() == TopUpRefundProviderStatus.SUCCEEDED) {
            try {
                transactionService.completeRefund(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), now());
            } catch (RuntimeException failure) {
                transactionService.markRefundReviewRequired(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), "TOP_UP_REFUNDED_DB_FINALIZE_FAILED");
            }
        } else if (preparation.providerStatus() == TopUpRefundProviderStatus.FAILED) {
            try {
                transactionService.compensateRefund(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), now());
            } catch (RuntimeException failure) {
                transactionService.markRefundReviewRequired(purchase.getPurchaseId(), purchase.getPaymentReference(),
                        preparation.attemptId(), "TOP_UP_REFUND_COMPENSATION_FAILED");
            }
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return purchase;
    }

    private TopUpPurchase purchase(PaymentTransaction payment, UUID userId) {
        if (!payment.getProductCode().isTopUpProduct() || payment.getTopUpPurchaseId() == null) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        TopUpPurchase purchase = transactionService.findOwnedPurchase(userId, payment.getTopUpPurchaseId());
        if (!validLink(payment, purchase)) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        return purchase;
    }

    private static boolean validLink(PaymentTransaction payment, TopUpPurchase purchase) {
        return payment.getUserId().equals(purchase.getUserId())
                && payment.getAmountKrw() != null && payment.getAmountKrw().equals(purchase.getPriceKrw())
                && "KRW".equals(payment.getCurrency())
                && payment.getPaymentReference() != null
                && payment.getPaymentReference().equals(purchase.getPaymentReference())
                && payment.getPaymentOrigin() == PaymentOrigin.PG
                && purchase.getCreditAmount() != null && purchase.getCreditAmount() > 0;
    }

    private static BusinessException ineligible(String reason) {
        return switch (reason) {
            case "CREDIT_EXPIRED" -> new BusinessException(ErrorCode.CREDIT_EXPIRED);
            case "REFUND_PROVIDER_UNAVAILABLE" -> new BusinessException(ErrorCode.PAYMENT_PURCHASE_DISABLED);
            default -> new BusinessException(ErrorCode.TOP_UP_REFUND_NOT_ALLOWED);
        };
    }

    private static TopUpRefundProviderStatus providerStatus(RefundOutcome outcome) {
        return switch (outcome) {
            case SUCCEEDED -> TopUpRefundProviderStatus.SUCCEEDED;
            case FAILED -> TopUpRefundProviderStatus.FAILED;
            case UNKNOWN -> TopUpRefundProviderStatus.UNKNOWN;
        };
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(clock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }
}
