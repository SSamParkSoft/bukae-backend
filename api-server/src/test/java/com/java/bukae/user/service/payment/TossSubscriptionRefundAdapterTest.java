package com.java.bukae.user.service.payment;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TossSubscriptionRefundAdapterTest {
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final String PAYMENT_KEY = "payment-key";

    @Test
    void statusUsesPreparedPartialSixMonthAmount() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        PaymentTransaction transaction = transaction();
        when(repository.findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                SUBSCRIPTION_ID, PaymentTransactionStatus.PAID, PaymentOrigin.PG))
                .thenReturn(java.util.Optional.of(transaction));
        when(client.getPayment(PAYMENT_KEY)).thenReturn(payment("PARTIAL_CANCELED", 6_900L,
                List.of(new TossPaymentResponse.Cancel("cancel-1", 6_900L, "refund", "2026-07-23T01:00:00Z", "DONE"))));

        TossSubscriptionRefundAdapter adapter = new TossSubscriptionRefundAdapter(
                repository, client, new BillingProperties(false, "toss"));

        assertThat(adapter.status(SUBSCRIPTION_ID, 6_900L, ATTEMPT_ID)).isEqualTo(RefundOutcome.SUCCEEDED);
    }

    @Test
    void cancelRequiresUnambiguousDoneCancellationAmount() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        PaymentTransaction transaction = transaction();
        when(repository.findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                SUBSCRIPTION_ID, PaymentTransactionStatus.PAID, PaymentOrigin.PG))
                .thenReturn(java.util.Optional.of(transaction));
        TossPaymentResponse ambiguous = payment("CANCELED", 6_900L, List.of(
                new TossPaymentResponse.Cancel("cancel-1", 6_900L, "refund", "2026-07-23T01:00:00Z", "DONE"),
                new TossPaymentResponse.Cancel("cancel-2", 6_900L, "duplicate", "2026-07-23T01:01:00Z", "DONE")));
        when(client.cancel(PAYMENT_KEY, 6_900L, "구독 환불", ATTEMPT_ID.toString())).thenReturn(ambiguous);
        when(client.getPayment(PAYMENT_KEY)).thenReturn(ambiguous);

        TossSubscriptionRefundAdapter adapter = new TossSubscriptionRefundAdapter(
                repository, client, new BillingProperties(false, "toss"));

        assertThat(adapter.refund(SUBSCRIPTION_ID, 6_900L, ATTEMPT_ID)).isEqualTo(RefundOutcome.UNKNOWN);
        verify(client).getPayment(PAYMENT_KEY);
    }

    @Test
    void alreadyCanceledErrorReconcilesByPaymentLookup() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        PaymentTransaction transaction = transaction();
        when(repository.findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                SUBSCRIPTION_ID, PaymentTransactionStatus.PAID, PaymentOrigin.PG))
                .thenReturn(java.util.Optional.of(transaction));
        when(client.cancel(PAYMENT_KEY, 6_900L, "구독 환불", ATTEMPT_ID.toString()))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT,
                        "ALREADY_CANCELED_PAYMENT", 400));
        when(client.getPayment(PAYMENT_KEY)).thenReturn(payment("PARTIAL_CANCELED", 6_900L,
                List.of(new TossPaymentResponse.Cancel("cancel-1", 6_900L, "refund", "2026-07-23T01:00:00Z", "DONE"))));

        TossSubscriptionRefundAdapter adapter = new TossSubscriptionRefundAdapter(
                repository, client, new BillingProperties(false, "toss"));

        assertThat(adapter.refund(SUBSCRIPTION_ID, 6_900L, ATTEMPT_ID)).isEqualTo(RefundOutcome.SUCCEEDED);
        verify(client).getPayment(PAYMENT_KEY);
    }

    private PaymentTransaction transaction() {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .productCode(BillingProductCode.PRO_SIX_MONTH)
                .status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG)
                .amountKrw(41_400L)
                .currency("KRW")
                .idempotencyKey(UUID.randomUUID().toString())
                .paymentReference(PAYMENT_KEY)
                .providerOrderId("order-1")
                .paidAt(LocalDateTime.of(2026, 7, 22, 1, 0))
                .statusChangedAt(LocalDateTime.of(2026, 7, 22, 1, 0))
                .build();
    }

    private TossPaymentResponse payment(String status, long cancelAmount,
                                         List<TossPaymentResponse.Cancel> cancels) {
        return new TossPaymentResponse(PAYMENT_KEY, "order-1", status, 41_400L, "KRW",
                "2026-07-22T01:00:00+09:00", 41_400L - cancelAmount,
                new TossPaymentResponse.Receipt("https://receipt.test/1"), cancels);
    }
}
