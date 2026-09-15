package com.java.bukae.user.service.payment;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local & !test")
@ConditionalOnProperty(prefix = "app.billing", name = "payment-adapter", havingValue = "toss")
public class TossSubscriptionRefundAdapter implements SubscriptionRefundPort {
    private static final String CURRENCY = "KRW";

    private final PaymentTransactionRepository transactionRepository;
    private final TossPaymentsClient tossPaymentsClient;
    private final BillingProperties billingProperties;

    public TossSubscriptionRefundAdapter(
            PaymentTransactionRepository transactionRepository,
            TossPaymentsClient tossPaymentsClient,
            BillingProperties billingProperties) {
        this.transactionRepository = transactionRepository;
        this.tossPaymentsClient = tossPaymentsClient;
        this.billingProperties = billingProperties;
    }

    @Override
    public boolean enabled() {
        // Purchase gating must not strand already-recorded refund reviews.
        return billingProperties.tossAdapterSelected();
    }

    @Override
    public RefundOutcome refund(UUID subscriptionId, long amountKrw, UUID attemptId) {
        requireAttempt(attemptId);
        PaymentTransaction transaction = resolve(subscriptionId, amountKrw);
        try {
            RefundOutcome mapped = map(transaction, amountKrw, tossPaymentsClient.cancel(
                    transaction.getPaymentReference(), amountKrw,
                    "구독 환불", attemptId.toString()));
            return mapped == RefundOutcome.UNKNOWN ? statusFor(transaction, amountKrw) : mapped;
        } catch (TossPaymentFailure failure) {
            if ("ALREADY_CANCELED_PAYMENT".equals(failure.providerCode())
                    || "PROVIDER_ERROR".equals(failure.providerCode())
                    || failure.httpStatus() == 409) {
                return statusFor(transaction, amountKrw);
            }
            if (failure.category() == TossPaymentFailure.Category.PERMANENT) {
                return RefundOutcome.FAILED;
            }
            return statusFor(transaction, amountKrw);
        } catch (RuntimeException failure) {
            return statusFor(transaction, amountKrw);
        }
    }

    @Override
    public RefundOutcome status(UUID subscriptionId, long amountKrw, UUID attemptId) {
        requireAttempt(attemptId);
        if (amountKrw <= 0) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        PaymentTransaction transaction = resolve(subscriptionId, amountKrw);
        return statusFor(transaction, amountKrw);
    }

    private RefundOutcome statusFor(PaymentTransaction transaction, long amountKrw) {
        try {
            return map(transaction, amountKrw,
                    tossPaymentsClient.getPayment(transaction.getPaymentReference()));
        } catch (RuntimeException failure) {
            return RefundOutcome.UNKNOWN;
        }
    }

    private RefundOutcome map(PaymentTransaction transaction, long amountKrw, TossPaymentResponse response) {
        if (!matchesPayment(transaction, response)) return RefundOutcome.UNKNOWN;
        boolean canceled = "CANCELED".equals(response.status())
                && response.balanceAmount() != null
                && response.balanceAmount() == 0L;
        long matchingCancels = response.cancels().stream()
                .filter(cancel -> cancel.transactionKey() != null && !cancel.transactionKey().isBlank())
                .filter(cancel -> "DONE".equals(cancel.cancelStatus()))
                .filter(cancel -> cancel.cancelAmount() == amountKrw)
                .count();
        return canceled && matchingCancels == 1 ? RefundOutcome.SUCCEEDED : RefundOutcome.UNKNOWN;
    }

    private static boolean matchesPayment(PaymentTransaction transaction, TossPaymentResponse response) {
        return response != null
                && transaction.getPaymentReference().equals(response.paymentKey())
                && (transaction.getProviderOrderId() == null
                    || transaction.getProviderOrderId().equals(response.orderId()))
                && CURRENCY.equals(response.currency())
                && response.totalAmount() == transaction.getAmountKrw();
    }

    private PaymentTransaction resolve(UUID subscriptionId, Long amountKrw) {
        if (subscriptionId == null) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        PaymentTransaction transaction = transactionRepository
                .findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                        subscriptionId, PaymentTransactionStatus.PAID, PaymentOrigin.PG)
                .filter(candidate -> candidate.getPaymentReference() != null
                        && !candidate.getPaymentReference().isBlank())
                .filter(candidate -> candidate.getProductCode() == BillingProductCode.PRO_MONTHLY
                        || candidate.getProductCode() == BillingProductCode.PRO_SIX_MONTH)
                .orElseThrow(() -> new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT));
        if (amountKrw != null && (amountKrw <= 0 || !amountKrw.equals(transaction.getAmountKrw()))) {
            throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
        }
        return transaction;
    }

    private static void requireAttempt(UUID attemptId) {
        if (attemptId == null) throw new BusinessException(ErrorCode.PAYMENT_STATE_CONFLICT);
    }
}
