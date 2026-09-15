package com.java.bukae.user.service.billing;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.service.payment.TossPaymentFailure;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.Instant;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TossBillingAuthorizationConfirmServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID TX_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final String CUSTOMER_KEY = "customer-key";
    private static final String ORDER_ID = "bukae_order_123";

    @Mock BillingProperties billingProperties;
    @Mock BillingAuthorizationService authorizationService;
    @Mock TossSubscriptionChargeTransactionService chargeService;
    @Mock TossPaymentsClient tossClient;
    @Mock TossSubscriptionSettlementTransactionService settlementService;

    private TossBillingAuthorizationConfirmService service;

    @BeforeEach
    void setUp() {
        when(billingProperties.tossEnabled()).thenReturn(true);
        service = new TossBillingAuthorizationConfirmService(
                billingProperties, authorizationService, chargeService, tossClient, settlementService);
    }

    @Test
    void chargesAndSettlesValidatedPaymentWithDoneResponse() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(BillingProductCode.PRO_MONTHLY, 15_900L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling("billing-key", CUSTOMER_KEY, ORDER_ID, "Bukae Pro 월간", 15_900L))
                .thenReturn(done(15_900L));
        when(settlementService.settle(eq(USER_ID), eq(SESSION_ID), any(ApprovedPayment.class)))
                .thenReturn(new TossSubscriptionSettlementTransactionService.SettlementResult(
                        TossSubscriptionSettlementTransactionService.SettlementStatus.PAID,
                        TX_ID, SUBSCRIPTION_ID));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo("PAID");
        assertThat(response.paymentTransactionId()).isEqualTo(TX_ID);
        assertThat(response.subscriptionId()).isEqualTo(SUBSCRIPTION_ID);
    }

    @Test
    void duplicatePaidClaimDoesNotChargeAgainAndReturnsCatalogCredits() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(
                new TossSubscriptionChargeTransactionService.Claim(
                        TossSubscriptionChargeTransactionService.ClaimOutcome.PAID, SESSION_ID, CUSTOMER_KEY,
                        ORDER_ID, 59_400L, "KRW", BillingProductCode.PRO_SIX_MONTH, null,
                        TX_ID, SUBSCRIPTION_ID));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo("PAID");
        verifyNoProviderCalls();
    }

    @Test
    void sixMonthClaimUsesServerAmountAndOrderName() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(
                BillingProductCode.PRO_SIX_MONTH, 59_400L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling("billing-key", CUSTOMER_KEY, ORDER_ID,
                "Bukae Pro 6개월", 59_400L)).thenReturn(done(59_400L));
        when(settlementService.settle(eq(USER_ID), eq(SESSION_ID), any(ApprovedPayment.class)))
                .thenReturn(new TossSubscriptionSettlementTransactionService.SettlementResult(
                        TossSubscriptionSettlementTransactionService.SettlementStatus.PAID,
                        TX_ID, SUBSCRIPTION_ID));

        var response = service.confirm(USER_ID,
                new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo("PAID");
        verify(tossClient).chargeBilling("billing-key", CUSTOMER_KEY, ORDER_ID,
                "Bukae Pro 6개월", 59_400L);
    }

    @Test
    void confirmingWithLinkedMethodReconcilesOnceWithoutCharging() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.CONFIRMING, null));
        TossSubscriptionChargeTransactionService.Claim claim = new TossSubscriptionChargeTransactionService.Claim(
                TossSubscriptionChargeTransactionService.ClaimOutcome.RECONCILE, SESSION_ID, CUSTOMER_KEY,
                ORDER_ID, 15_900L, "KRW", BillingProductCode.PRO_MONTHLY, null, TX_ID, null);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.getPaymentByOrderId(ORDER_ID)).thenReturn(done(15_900L));
        when(settlementService.settle(eq(USER_ID), eq(SESSION_ID), any(ApprovedPayment.class)))
                .thenReturn(new TossSubscriptionSettlementTransactionService.SettlementResult(
                        TossSubscriptionSettlementTransactionService.SettlementStatus.PAID,
                        TX_ID, SUBSCRIPTION_ID));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo("PAID");
        verify(tossClient).getPaymentByOrderId(ORDER_ID);
        verify(tossClient, never()).chargeBilling(any(), any(), any(), any(), any(Long.class));
    }

    @Test
    void permanentChargeFailureDisablesMethodDeletesKeyAndMarksFailed() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(BillingProductCode.PRO_MONTHLY, 15_900L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling(any(), any(), any(), any(), eq(15_900L)))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "REJECT_CARD_PAYMENT", 400));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo(BillingCheckoutStatus.FAILED.name());
        verify(chargeService).disablePaymentMethod(USER_ID, SESSION_ID);
        verify(tossClient).deleteBillingKey("billing-key");
        verify(chargeService).recordTerminal(eq(USER_ID), eq(SESSION_ID), eq(BillingCheckoutStatus.FAILED), eq("REJECT_CARD_PAYMENT"));
    }

    @Test
    void idempotentRequestProcessingReconcilesSameOrderDoneWithoutDeletingBillingKey() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(BillingProductCode.PRO_MONTHLY, 15_900L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling(any(), any(), any(), any(), eq(15_900L)))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.TEMPORARY,
                        "IDEMPOTENT_REQUEST_PROCESSING", 409));
        when(tossClient.getPaymentByOrderId(ORDER_ID)).thenReturn(done(15_900L));
        when(settlementService.settle(eq(USER_ID), eq(SESSION_ID), any(ApprovedPayment.class)))
                .thenReturn(new TossSubscriptionSettlementTransactionService.SettlementResult(
                        TossSubscriptionSettlementTransactionService.SettlementStatus.PAID,
                        TX_ID, SUBSCRIPTION_ID));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo(BillingCheckoutStatus.PAID.name());
        verify(tossClient).getPaymentByOrderId(ORDER_ID);
        verify(chargeService, never()).disablePaymentMethod(any(), any());
        verify(tossClient, never()).deleteBillingKey(any());
    }

    @Test
    void unknownChargeReconcilesOnceAndReviewsWhenProviderDoesNotMatch() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(BillingProductCode.PRO_MONTHLY, 15_900L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling(any(), any(), any(), any(), eq(15_900L)))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));
        when(tossClient.getPaymentByOrderId(ORDER_ID))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0));

        TossBillingAuthorizationConfirmResponse response = service.confirm(
                USER_ID, new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo(BillingCheckoutStatus.REVIEW_REQUIRED.name());
        verify(tossClient).getPaymentByOrderId(ORDER_ID);
        verify(tossClient, never()).deleteBillingKey(any());
        verify(chargeService, never()).disablePaymentMethod(any(), any());
        verify(chargeService).recordTerminal(eq(USER_ID), eq(SESSION_ID),
                eq(BillingCheckoutStatus.REVIEW_REQUIRED), eq("PAYMENT_RECONCILIATION_REQUIRED"));
    }

    @Test
    void deleteFailureReconcilesOnceAndSettlesMatchingProviderPayment() {
        when(authorizationService.authorize(USER_ID, SESSION_ID, "auth", CUSTOMER_KEY))
                .thenReturn(new BillingAuthorizationService.AuthorizationResult(
                        BillingCheckoutStatus.AUTHENTICATED, UUID.randomUUID()));
        TossSubscriptionChargeTransactionService.Claim claim = claimed(BillingProductCode.PRO_MONTHLY, 15_900L);
        when(chargeService.claim(USER_ID, SESSION_ID, CUSTOMER_KEY)).thenReturn(claim);
        when(tossClient.chargeBilling(any(), any(), any(), any(), eq(15_900L)))
                .thenThrow(new TossPaymentFailure(TossPaymentFailure.Category.PERMANENT, "CARD_DECLINED", 400));
        org.mockito.Mockito.doThrow(new TossPaymentFailure(TossPaymentFailure.Category.UNKNOWN, "NETWORK_TIMEOUT", 0))
                .when(tossClient).deleteBillingKey("billing-key");
        when(tossClient.getPaymentByOrderId(ORDER_ID)).thenReturn(done(15_900L));
        when(settlementService.settle(eq(USER_ID), eq(SESSION_ID), any(ApprovedPayment.class)))
                .thenReturn(new TossSubscriptionSettlementTransactionService.SettlementResult(
                        TossSubscriptionSettlementTransactionService.SettlementStatus.PAID,
                        TX_ID, SUBSCRIPTION_ID));

        var response = service.confirm(USER_ID,
                new TossBillingAuthorizationConfirmRequest(SESSION_ID, "auth", CUSTOMER_KEY));

        assertThat(response.status()).isEqualTo("PAID");
        verify(tossClient).getPaymentByOrderId(ORDER_ID);
        verify(tossClient, times(1)).chargeBilling(any(), any(), any(), any(), eq(15_900L));
    }

    private TossSubscriptionChargeTransactionService.Claim claimed(BillingProductCode productCode, long amount) {
        return new TossSubscriptionChargeTransactionService.Claim(
                TossSubscriptionChargeTransactionService.ClaimOutcome.CLAIMED, SESSION_ID, CUSTOMER_KEY,
                ORDER_ID, amount, "KRW", productCode, "billing-key", TX_ID, null);
    }

    private TossPaymentResponse done(long amount) {
        return new TossPaymentResponse("payment-key", ORDER_ID, "DONE", amount, "KRW",
                "2026-07-23T03:00:00+09:00", new TossPaymentResponse.Receipt("https://receipt.example.test/1"));
    }

    private void verifyNoProviderCalls() {
        verify(tossClient, never()).chargeBilling(any(), any(), any(), any(), any(Long.class));
        verify(tossClient, never()).getPaymentByOrderId(any());
        verify(tossClient, never()).deleteBillingKey(any());
    }
}
