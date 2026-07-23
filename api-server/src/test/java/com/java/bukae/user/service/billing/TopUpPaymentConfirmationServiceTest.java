package com.java.bukae.user.service.billing;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.OneTimePaymentConfirmRequest;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import com.java.bukae.user.service.purchase.TopUpPurchaseTransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TopUpPaymentConfirmationServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID TX_ID = UUID.randomUUID();
    private static final UUID PURCHASE_ID = UUID.randomUUID();
    private static final String ORDER_ID = "bukae_topup_order";
    private static final Instant NOW = Instant.parse("2026-07-23T00:00:00Z");

    @Mock BillingProperties billingProperties;
    @Mock TopUpPurchaseTransactionService transactionService;
    @Mock TossPaymentsClient tossPaymentsClient;

    private TopUpPaymentConfirmationService service;

    @BeforeEach
    void setUp() {
        when(billingProperties.tossEnabled()).thenReturn(true);
        service = new TopUpPaymentConfirmationService(
                billingProperties, transactionService, tossPaymentsClient,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void directConfirmRequiresProviderPaymentKeyToMatchRequest() {
        OneTimePaymentConfirmRequest request = request("request-payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED, 0L));
        when(tossPaymentsClient.confirmPayment("request-payment-key", ORDER_ID, 10_000L))
                .thenReturn(done("different-provider-key"));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("REVIEW_REQUIRED");
        verify(transactionService).recordBillingTerminal(
                USER_ID, SESSION_ID, com.java.bukae.user.entity.billing.BillingCheckoutStatus.REVIEW_REQUIRED,
                "PAYMENT_RESPONSE_MISMATCH");
        verify(transactionService, never()).settleBillingPayment(
                any(), any(), any(), any(Long.class), any(), any());
    }

    @Test
    void matchingDirectConfirmSettlesAndReturnsPaid() {
        OneTimePaymentConfirmRequest request = request("payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED, 0L));
        TossPaymentResponse payment = done("payment-key");
        when(tossPaymentsClient.confirmPayment("payment-key", ORDER_ID, 10_000L)).thenReturn(payment);
        when(transactionService.settleBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), eq(payment), any()))
                .thenReturn(settlement(TopUpPurchaseTransactionService.OneTimeOutcome.PAID, 7_000L));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.grantedCredits()).isEqualTo(7_000L);
    }

    @Test
    void unknownConfirmReconcilesByOrderWithoutSecondConfirm() {
        OneTimePaymentConfirmRequest request = request("request-payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED, 0L));
        when(tossPaymentsClient.confirmPayment("request-payment-key", ORDER_ID, 10_000L))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));
        TossPaymentResponse providerPayment = done("provider-payment-key");
        when(tossPaymentsClient.getPaymentByOrderId(ORDER_ID)).thenReturn(providerPayment);
        when(transactionService.settleBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), eq(providerPayment), any()))
                .thenReturn(settlement(TopUpPurchaseTransactionService.OneTimeOutcome.PAID, 7_000L));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("PAID");
        verify(tossPaymentsClient).getPaymentByOrderId(ORDER_ID);
    }

    @Test
    void duplicatePaidUsesPersistedCreditAmountAndDoesNotCallProvider() {
        OneTimePaymentConfirmRequest request = request("payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.PAID, 7_000L));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.grantedCredits()).isEqualTo(7_000L);
        verifyNoProviderCalls();
    }

    @Test
    void duplicateFailedReturnsFailedWithoutMutatingToReview() {
        OneTimePaymentConfirmRequest request = request("payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.FAILED, 0L));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("FAILED");
        verify(transactionService, never()).recordBillingTerminal(any(), any(), any(), any());
        verifyNoProviderCalls();
    }

    @Test
    void expiredCheckoutKeepsExpiredStatus() {
        OneTimePaymentConfirmRequest request = request("payment-key");
        when(transactionService.claimBillingPayment(
                eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(10_000L), any()))
                .thenReturn(claim(TopUpPurchaseTransactionService.OneTimeOutcome.EXPIRED, 0L));

        var response = service.confirm(USER_ID, request);

        assertThat(response.status()).isEqualTo("EXPIRED");
        verifyNoProviderCalls();
    }

    private OneTimePaymentConfirmRequest request(String paymentKey) {
        return new OneTimePaymentConfirmRequest(SESSION_ID, paymentKey, ORDER_ID, 10_000L);
    }

    private TopUpPurchaseTransactionService.OneTimeClaim claim(
            TopUpPurchaseTransactionService.OneTimeOutcome outcome, long credits) {
        return new TopUpPurchaseTransactionService.OneTimeClaim(outcome, SESSION_ID, TX_ID, PURCHASE_ID, credits);
    }

    private TopUpPurchaseTransactionService.OneTimeSettlement settlement(
            TopUpPurchaseTransactionService.OneTimeOutcome outcome, long credits) {
        return new TopUpPurchaseTransactionService.OneTimeSettlement(outcome, SESSION_ID, TX_ID, PURCHASE_ID, credits);
    }

    private TossPaymentResponse done(String paymentKey) {
        return new TossPaymentResponse(paymentKey, ORDER_ID, "DONE", 10_000L, "KRW",
                "2026-07-23T09:00:00+09:00", null);
    }

    private void verifyNoProviderCalls() {
        verify(tossPaymentsClient, never()).confirmPayment(any(), any(), any(Long.class));
        verify(tossPaymentsClient, never()).getPaymentByOrderId(any());
    }
}
