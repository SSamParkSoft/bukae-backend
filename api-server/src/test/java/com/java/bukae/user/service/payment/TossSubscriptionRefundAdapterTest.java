package com.java.bukae.user.service.payment;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class TossSubscriptionRefundAdapterTest {
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final String PAYMENT_KEY = "payment-key";
    private static final long AMOUNT = 59_400L;

    @Test
    void fullRefundRequiresCanceledDoneCancelAndZeroBalance() {
        PaymentTransactionRepository repository = repository();
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(client.cancel(PAYMENT_KEY, AMOUNT, "구독 환불", ATTEMPT_ID.toString()))
                .thenReturn(payment("CANCELED", 0L, List.of(doneCancel(AMOUNT))));

        RefundOutcome outcome = adapter(repository, client)
                .refund(SUBSCRIPTION_ID, AMOUNT, ATTEMPT_ID);

        assertThat(outcome).isEqualTo(RefundOutcome.SUCCEEDED);
        verify(client, never()).getPayment(anyString());
    }

    @Test
    void partialCanceledFullAmountRemainsUnknown() {
        PaymentTransactionRepository repository = repository();
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        TossPaymentResponse partial = payment("PARTIAL_CANCELED", 0L, List.of(doneCancel(AMOUNT)));
        when(client.cancel(PAYMENT_KEY, AMOUNT, "구독 환불", ATTEMPT_ID.toString())).thenReturn(partial);
        when(client.getPayment(PAYMENT_KEY)).thenReturn(partial);

        RefundOutcome outcome = adapter(repository, client)
                .refund(SUBSCRIPTION_ID, AMOUNT, ATTEMPT_ID);

        assertThat(outcome).isEqualTo(RefundOutcome.UNKNOWN);
        verify(client).getPayment(PAYMENT_KEY);
    }

    @Test
    void canceledWithRemainingBalanceRemainsUnknown() {
        PaymentTransactionRepository repository = repository();
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(client.getPayment(PAYMENT_KEY))
                .thenReturn(payment("CANCELED", 1L, List.of(doneCancel(AMOUNT))));

        assertThat(adapter(repository, client).status(SUBSCRIPTION_ID, AMOUNT, ATTEMPT_ID))
                .isEqualTo(RefundOutcome.UNKNOWN);
    }

    @Test
    void alreadyCanceledErrorReconcilesByPaymentLookup() {
        PaymentTransactionRepository repository = repository();
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(client.cancel(PAYMENT_KEY, AMOUNT, "구독 환불", ATTEMPT_ID.toString()))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT,
                        "ALREADY_CANCELED_PAYMENT", 400));
        when(client.getPayment(PAYMENT_KEY))
                .thenReturn(payment("CANCELED", 0L, List.of(doneCancel(AMOUNT))));

        assertThat(adapter(repository, client).refund(SUBSCRIPTION_ID, AMOUNT, ATTEMPT_ID))
                .isEqualTo(RefundOutcome.SUCCEEDED);
    }

    private PaymentTransactionRepository repository() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        when(repository.findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                SUBSCRIPTION_ID, PaymentTransactionStatus.PAID, PaymentOrigin.PG))
                .thenReturn(Optional.of(PaymentTransaction.builder()
                        .paymentTransactionId(UUID.randomUUID()).userId(UUID.randomUUID())
                        .productCode(BillingProductCode.PRO_SIX_MONTH)
                        .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.PG)
                        .amountKrw(AMOUNT).currency("KRW").idempotencyKey("idempotency")
                        .paymentReference(PAYMENT_KEY).providerOrderId("order-1")
                        .subscriptionId(SUBSCRIPTION_ID)
                        .paidAt(LocalDateTime.of(2026, 7, 22, 1, 0))
                        .statusChangedAt(LocalDateTime.of(2026, 7, 22, 1, 0)).build()));
        return repository;
    }

    private TossSubscriptionRefundAdapter adapter(
            PaymentTransactionRepository repository, TossPaymentsClient client) {
        return new TossSubscriptionRefundAdapter(repository, client, new BillingProperties(false, "toss"));
    }

    private TossPaymentResponse payment(
            String status, long balanceAmount, List<TossPaymentResponse.Cancel> cancels) {
        return new TossPaymentResponse(PAYMENT_KEY, "order-1", status, AMOUNT, "KRW",
                "2026-07-22T01:00:00+09:00", balanceAmount,
                new TossPaymentResponse.Receipt("https://receipt.test/1"), cancels);
    }

    private TossPaymentResponse.Cancel doneCancel(long amount) {
        return new TossPaymentResponse.Cancel(
                "cancel-1", amount, "refund", "2026-07-23T01:00:00Z", "DONE");
    }
}
