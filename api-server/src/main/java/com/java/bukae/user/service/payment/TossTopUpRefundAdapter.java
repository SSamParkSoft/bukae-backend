package com.java.bukae.user.service.payment;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
@Profile("!local & !test")
@ConditionalOnProperty(prefix = "app.billing", name = "payment-adapter", havingValue = "toss")
public class TossTopUpRefundAdapter implements TopUpRefundPort {
    private final TossPaymentsClient tossPaymentsClient;
    private final BillingProperties billingProperties;
    private final PaymentTransactionRepository transactionRepository;

    public TossTopUpRefundAdapter(TossPaymentsClient tossPaymentsClient, BillingProperties billingProperties,
                                  PaymentTransactionRepository transactionRepository) {
        this.tossPaymentsClient = tossPaymentsClient;
        this.billingProperties = billingProperties;
        this.transactionRepository = transactionRepository;
    }

    @Override public boolean enabled() { return billingProperties.tossAdapterSelected(); }

    @Override
    public RefundOutcome refund(String paymentReference, long amountKrw, UUID attemptId) {
        PaymentTransaction transaction = transactionRepository.findByPaymentReference(paymentReference).orElse(null);
        if (!validTransaction(transaction, amountKrw)) return RefundOutcome.UNKNOWN;
        try {
            return map(tossPaymentsClient.cancel(paymentReference, amountKrw,
                    "미사용 충전 크레딧 환불", attemptId.toString()), paymentReference, amountKrw);
        } catch (TossPaymentFailure failure) {
            if ("ALREADY_CANCELED_PAYMENT".equals(failure.providerCode()) || failure.httpStatus() == 409) {
                return status(paymentReference, amountKrw, attemptId);
            }
            if (failure.category() == TossPaymentFailure.Category.PERMANENT) return RefundOutcome.FAILED;
            return status(paymentReference, amountKrw, attemptId);
        } catch (RuntimeException failure) {
            return status(paymentReference, amountKrw, attemptId);
        }
    }

    @Override
    public RefundOutcome status(String paymentReference, long amountKrw, UUID attemptId) {
        PaymentTransaction transaction = transactionRepository.findByPaymentReference(paymentReference).orElse(null);
        if (!validTransaction(transaction, amountKrw)) return RefundOutcome.UNKNOWN;
        try {
            return map(tossPaymentsClient.getPayment(paymentReference), paymentReference, amountKrw);
        } catch (RuntimeException failure) {
            return RefundOutcome.UNKNOWN;
        }
    }

    private RefundOutcome map(TossPaymentResponse response, String paymentReference, long amountKrw) {
        PaymentTransaction transaction = transactionRepository.findByPaymentReference(paymentReference).orElse(null);
        if (!validTransaction(transaction, amountKrw) || transaction.getProviderOrderId() == null
                || response == null || !paymentReference.equals(response.paymentKey())
                || !transaction.getProviderOrderId().equals(response.orderId())
                || response.totalAmount() != amountKrw || !"KRW".equals(response.currency())) return RefundOutcome.UNKNOWN;
        long canceledAmount = response.cancels().stream()
                .filter(cancel -> "DONE".equals(cancel.cancelStatus()))
                .filter(cancel -> cancel.transactionKey() != null && !cancel.transactionKey().isBlank())
                .mapToLong(TossPaymentResponse.Cancel::cancelAmount)
                .sum();
        boolean fullCanceled = "CANCELED".equals(response.status())
                && canceledAmount == amountKrw
                && response.balanceAmount() != null
                && response.balanceAmount() == 0L;
        return fullCanceled ? RefundOutcome.SUCCEEDED : RefundOutcome.UNKNOWN;
    }

    private static boolean validTransaction(PaymentTransaction transaction, long amountKrw) {
        return transaction != null && transaction.getPaymentOrigin() == PaymentOrigin.PG
                && transaction.getProductCode() != null && transaction.getProductCode().isTopUpProduct()
                && transaction.getTopUpPurchaseId() != null
                && transaction.getAmountKrw() != null && transaction.getAmountKrw() == amountKrw
                && "KRW".equals(transaction.getCurrency())
                && transaction.getPaymentReference() != null && !transaction.getPaymentReference().isBlank()
                && transaction.getProviderOrderId() != null && !transaction.getProviderOrderId().isBlank();
    }
}
