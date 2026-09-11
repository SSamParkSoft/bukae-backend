package com.java.bukae.user.service.purchase;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.dto.billing.TopUpRefundQuoteResponse;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentOrigin;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.purchase.TopUpRefundProviderStatus;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.payment.RefundOutcome;
import com.java.bukae.user.service.payment.TopUpRefundPort;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TopUpRefundApplicationServiceTest {
    private final UUID userId = UUID.randomUUID();
    private final UUID paymentId = UUID.randomUUID();
    private final UUID purchaseId = UUID.randomUUID();
    @Mock PaymentTransactionRepository transactions;
    @Mock TopUpRefundQuoteService quoteService;
    @Mock TopUpPurchaseTransactionService transactionService;
    @Mock TopUpRefundPort refundPort;
    private TopUpRefundApplicationService service;
    private PaymentTransaction payment;
    private TopUpPurchase purchase;

    @BeforeEach
    void setUp() {
        service = new TopUpRefundApplicationService(transactions, quoteService, transactionService, refundPort,
                Clock.fixed(Instant.parse("2026-09-11T03:00:00Z"), ZoneOffset.UTC));
        payment = PaymentTransaction.builder().paymentTransactionId(paymentId).userId(userId)
                .productCode(BillingProductCode.TOP_UP_7000).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(10_000L).currency("KRW")
                .paymentReference("pay-key").topUpPurchaseId(purchaseId).idempotencyKey("order")
                .statusChangedAt(LocalDateTime.of(2026, 9, 11, 12, 0)).build();
        purchase = TopUpPurchase.builder().purchaseId(purchaseId).userId(userId)
                .status(TopUpPurchaseStatus.PAID).policyVersion("v1").priceKrw(10_000L)
                .creditAmount(7_000L).paymentReference("pay-key").idempotencyKey("purchase").build();
        when(transactions.findByPaymentTransactionIdAndUserId(paymentId, userId)).thenReturn(Optional.of(payment));
        when(transactionService.findOwnedPurchase(userId, purchaseId)).thenReturn(purchase);
        when(refundPort.enabled()).thenReturn(true);
    }

    @Test
    void successfulRefund_recordsProviderBeforeCompletingLedger() {
        UUID attemptId = UUID.randomUUID();
        TopUpRefundPreparation prepared = new TopUpRefundPreparation(null, attemptId, 10_000L);
        TopUpRefundPreparation started = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.CALL_STARTED, true);
        TopUpRefundPreparation succeeded = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.SUCCEEDED, false);
        when(quoteService.quote(userId, paymentId)).thenReturn(new TopUpRefundQuoteResponse(true, 10_000L, null));
        when(transactionService.prepareRefund(eq(purchaseId), eq("pay-key"), any())).thenReturn(prepared);
        when(transactionService.markRefundProviderCallStarted(eq(purchaseId), eq("pay-key"))).thenReturn(started);
        when(refundPort.refund("pay-key", 10_000L, attemptId)).thenReturn(RefundOutcome.SUCCEEDED);
        when(transactionService.recordRefundProviderStatus(purchaseId, "pay-key", attemptId,
                TopUpRefundProviderStatus.SUCCEEDED, "TOP_UP_REFUND_PROVIDER_SUCCEEDED")).thenReturn(succeeded);

        service.requestRefund(userId, paymentId, 10_000L);

        verify(transactionService).completeRefund(eq(purchaseId), eq("pay-key"), eq(attemptId), any());
        verify(refundPort).refund("pay-key", 10_000L, attemptId);
    }

    @Test
    void definitiveProviderFailure_compensatesAndDoesNotReturnCompleted() {
        UUID attemptId = UUID.randomUUID();
        TopUpRefundPreparation prepared = new TopUpRefundPreparation(null, attemptId, 10_000L);
        TopUpRefundPreparation started = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.CALL_STARTED, true);
        TopUpRefundPreparation failed = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.FAILED, false);
        when(quoteService.quote(userId, paymentId)).thenReturn(new TopUpRefundQuoteResponse(true, 10_000L, null));
        when(transactionService.prepareRefund(eq(purchaseId), eq("pay-key"), any())).thenReturn(prepared);
        when(transactionService.markRefundProviderCallStarted(eq(purchaseId), eq("pay-key"))).thenReturn(started);
        when(refundPort.refund("pay-key", 10_000L, attemptId)).thenReturn(RefundOutcome.FAILED);
        when(transactionService.recordRefundProviderStatus(purchaseId, "pay-key", attemptId,
                TopUpRefundProviderStatus.FAILED, "TOP_UP_REFUND_PROVIDER_FAILED")).thenReturn(failed);

        assertThatThrownBy(() -> service.requestRefund(userId, paymentId, 10_000L))
                .isInstanceOf(BusinessException.class);
        verify(transactionService).compensateRefund(eq(purchaseId), eq("pay-key"), eq(attemptId), any());
        verify(transactionService, never()).completeRefund(any(), any(), any(), any());
    }

    @Test
    void preparedAttemptReadDoesNotStartProviderRefund() {
        purchase.markRefundPending(LocalDateTime.of(2026, 9, 11, 11, 0));
        service.reconcileIfPending(userId, paymentId);

        verify(refundPort, never()).refund(anyString(), anyLong(), any());
        verify(refundPort, never()).status(anyString(), anyLong(), any());
    }

    @Test
    void competingPreparedAttemptDoesNotCallProviderRefundTwice() {
        UUID attemptId = UUID.randomUUID();
        TopUpRefundPreparation prepared = new TopUpRefundPreparation(null, attemptId, 10_000L);
        TopUpRefundPreparation notClaimed = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.CALL_STARTED, false);
        TopUpRefundPreparation unknown = new TopUpRefundPreparation(null, attemptId, 10_000L,
                TopUpRefundProviderStatus.UNKNOWN, false);
        when(quoteService.quote(userId, paymentId)).thenReturn(new TopUpRefundQuoteResponse(true, 10_000L, null));
        when(transactionService.prepareRefund(eq(purchaseId), eq("pay-key"), any())).thenReturn(prepared);
        when(transactionService.markRefundProviderCallStarted(eq(purchaseId), eq("pay-key"))).thenReturn(notClaimed);
        when(refundPort.status("pay-key", 10_000L, attemptId)).thenReturn(RefundOutcome.UNKNOWN);
        when(transactionService.recordRefundProviderStatus(purchaseId, "pay-key", attemptId,
                TopUpRefundProviderStatus.UNKNOWN, "TOP_UP_REFUND_RECONCILED_UNKNOWN")).thenReturn(unknown);

        service.requestRefund(userId, paymentId, 10_000L);

        verify(refundPort, never()).refund(anyString(), anyLong(), any());
        verify(refundPort).status("pay-key", 10_000L, attemptId);
    }

    @Test
    void persistedProviderSuccess_retryOnlyFinalizesWithoutSecondProviderCall() {
        UUID firstAttempt = UUID.randomUUID();
        TopUpRefundPreparation prepared = new TopUpRefundPreparation(null, firstAttempt, 10_000L);
        TopUpRefundPreparation started = new TopUpRefundPreparation(null, firstAttempt, 10_000L,
                TopUpRefundProviderStatus.CALL_STARTED, true);
        TopUpRefundPreparation succeeded = new TopUpRefundPreparation(null, firstAttempt, 10_000L,
                TopUpRefundProviderStatus.SUCCEEDED, false);
        when(quoteService.quote(userId, paymentId)).thenReturn(new TopUpRefundQuoteResponse(true, 10_000L, null));
        when(transactionService.prepareRefund(eq(purchaseId), eq("pay-key"), any()))
                .thenReturn(prepared)
                .thenReturn(succeeded);
        when(transactionService.markRefundProviderCallStarted(eq(purchaseId), eq("pay-key"))).thenReturn(started);
        when(refundPort.refund("pay-key", 10_000L, firstAttempt)).thenReturn(RefundOutcome.SUCCEEDED);
        when(transactionService.recordRefundProviderStatus(purchaseId, "pay-key", firstAttempt,
                TopUpRefundProviderStatus.SUCCEEDED, "TOP_UP_REFUND_PROVIDER_SUCCEEDED")).thenReturn(succeeded);
        when(transactionService.completeRefund(eq(purchaseId), eq("pay-key"), eq(firstAttempt), any()))
                .thenThrow(new RuntimeException("database finalize failed"))
                .thenReturn(mock(com.java.bukae.user.entity.credit.CreditEvent.class));

        service.requestRefund(userId, paymentId, 10_000L);
        purchase.markRefundPending(LocalDateTime.of(2026, 9, 11, 11, 0));
        purchase.recordRefundProviderStatus(TopUpRefundProviderStatus.SUCCEEDED, "persisted success");
        when(transactionService.findOwnedPurchase(userId, purchaseId)).thenReturn(purchase);
        when(quoteService.validRefundProvenance(userId, payment, purchase)).thenReturn(true);

        service.requestRefund(userId, paymentId, 10_000L);

        verify(refundPort, times(1)).refund("pay-key", 10_000L, firstAttempt);
        verify(transactionService, times(2)).completeRefund(eq(purchaseId), eq("pay-key"), eq(firstAttempt), any());
        verify(transactionService).markRefundReviewRequired(eq(purchaseId), eq("pay-key"), eq(firstAttempt),
                eq("TOP_UP_REFUNDED_DB_FINALIZE_FAILED"));
    }
}
