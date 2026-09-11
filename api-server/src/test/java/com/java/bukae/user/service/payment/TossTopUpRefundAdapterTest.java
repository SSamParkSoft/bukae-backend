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
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class TossTopUpRefundAdapterTest {
    private static final UUID ATTEMPT_ID = UUID.randomUUID();
    private static final String PAYMENT_KEY = "payment-key";
    private static final String ORDER_ID = "order-1";
    private static final long AMOUNT = 9_900L;

    @Test
    void statusAcceptsOnlyFullCanceledPaymentWithValidCancelTransactionKey() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(repository.findByPaymentReference(PAYMENT_KEY)).thenReturn(Optional.of(transaction()));
        when(client.getPayment(PAYMENT_KEY)).thenReturn(payment("CANCELED", AMOUNT,
                List.of(new TossPaymentResponse.Cancel("cancel-1", AMOUNT, "refund", "2026-09-11T01:00:00Z", "DONE")), 0L));

        TossTopUpRefundAdapter adapter = new TossTopUpRefundAdapter(client,
                new BillingProperties(false, "toss"), repository);

        assertThat(adapter.status(PAYMENT_KEY, AMOUNT, ATTEMPT_ID)).isEqualTo(RefundOutcome.SUCCEEDED);
    }

    @Test
    void statusRejectsPartialCanceledPaymentEvenWhenCancelAmountMatches() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(repository.findByPaymentReference(PAYMENT_KEY)).thenReturn(Optional.of(transaction()));
        when(client.getPayment(PAYMENT_KEY)).thenReturn(payment("PARTIAL_CANCELED", AMOUNT,
                List.of(new TossPaymentResponse.Cancel("cancel-1", AMOUNT, "refund", "2026-09-11T01:00:00Z", "DONE")), 0L));

        TossTopUpRefundAdapter adapter = new TossTopUpRefundAdapter(client,
                new BillingProperties(false, "toss"), repository);

        assertThat(adapter.status(PAYMENT_KEY, AMOUNT, ATTEMPT_ID)).isEqualTo(RefundOutcome.UNKNOWN);
    }

    @Test
    void statusRejectsDoneCancellationWithoutTransactionKey() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(repository.findByPaymentReference(PAYMENT_KEY)).thenReturn(Optional.of(transaction()));
        when(client.getPayment(PAYMENT_KEY)).thenReturn(payment("CANCELED", AMOUNT,
                List.of(new TossPaymentResponse.Cancel("", AMOUNT, "refund", "2026-09-11T01:00:00Z", "DONE")), 0L));

        TossTopUpRefundAdapter adapter = new TossTopUpRefundAdapter(client,
                new BillingProperties(false, "toss"), repository);

        assertThat(adapter.status(PAYMENT_KEY, AMOUNT, ATTEMPT_ID)).isEqualTo(RefundOutcome.UNKNOWN);
    }

    @Test
    void refundDoesNotCallProviderWhenLocalOrderIdIsMissing() {
        PaymentTransactionRepository repository = mock(PaymentTransactionRepository.class);
        TossPaymentsClient client = mock(TossPaymentsClient.class);
        when(repository.findByPaymentReference(PAYMENT_KEY)).thenReturn(Optional.of(transaction(" ")));

        TossTopUpRefundAdapter adapter = new TossTopUpRefundAdapter(client,
                new BillingProperties(false, "toss"), repository);

        assertThat(adapter.refund(PAYMENT_KEY, AMOUNT, ATTEMPT_ID)).isEqualTo(RefundOutcome.UNKNOWN);
        verifyNoInteractions(client);
    }

    private PaymentTransaction transaction() {
        return transaction(ORDER_ID);
    }

    private PaymentTransaction transaction(String providerOrderId) {
        return PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .productCode(BillingProductCode.SERVICE_PASS_7000)
                .status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG)
                .amountKrw(AMOUNT)
                .currency("KRW")
                .idempotencyKey(UUID.randomUUID().toString())
                .paymentReference(PAYMENT_KEY)
                .providerOrderId(providerOrderId)
                .topUpPurchaseId(UUID.randomUUID())
                .paidAt(LocalDateTime.of(2026, 9, 11, 1, 0))
                .statusChangedAt(LocalDateTime.of(2026, 9, 11, 1, 0))
                .build();
    }

    private TossPaymentResponse payment(String status, long cancelAmount,
                                         List<TossPaymentResponse.Cancel> cancels, Long balanceAmount) {
        return new TossPaymentResponse(PAYMENT_KEY, ORDER_ID, status, AMOUNT, "KRW",
                "2026-09-11T01:00:00+09:00", balanceAmount,
                new TossPaymentResponse.Receipt("https://receipt.test/1"), cancels);
    }
}
