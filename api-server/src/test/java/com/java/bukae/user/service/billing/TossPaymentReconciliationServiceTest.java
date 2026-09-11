package com.java.bukae.user.service.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.user.entity.billing.BillingCheckoutSession;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.billing.PaymentTransaction;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.payment.TossPaymentResponse;
import com.java.bukae.user.service.payment.TossPaymentsClient;
import com.java.bukae.user.service.purchase.TopUpPurchaseTransactionService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class TossPaymentReconciliationServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final String ORDER_ID = "order-reconcile-1";
    private TossWebhookIngestionService ingestion;
    private TossPaymentsClient tossClient;
    private BillingCheckoutSessionRepository sessionRepository;
    private PaymentTransactionRepository transactionRepository;
    private TopUpPurchaseTransactionService topUpTransaction;
    private TossPaymentReconciliationService service;

    @BeforeEach
    void setUp() {
        ingestion = mock(TossWebhookIngestionService.class);
        tossClient = mock(TossPaymentsClient.class);
        sessionRepository = mock(BillingCheckoutSessionRepository.class);
        transactionRepository = mock(PaymentTransactionRepository.class);
        topUpTransaction = mock(TopUpPurchaseTransactionService.class);
        service = new TossPaymentReconciliationService(ingestion, tossClient, sessionRepository,
                transactionRepository, topUpTransaction,
                Clock.fixed(Instant.parse("2026-07-23T00:00:00Z"), ZoneOffset.UTC));
    }

    @Test
    void billingDeletedIsDurableReviewAndNeverScansEncryptedMethods() {
        UUID eventId = UUID.randomUUID();
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "BILLING_DELETED", null, null, null,
                new ObjectMapper().createObjectNode().put("billingKeyFingerprint", "fingerprint")));

        service.reconcile(eventId);

        verify(ingestion).markReviewRequired(eventId, "BILLING_DELETED_MANUAL_RECONCILIATION");
        verifyNoInteractions(tossClient, sessionRepository, transactionRepository);
    }

    @Test
    void approvedSubscriptionWebhookIsAcknowledgedWithoutEntitlementSettlement() {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        TossPaymentResponse payment = new TossPaymentResponse(
                "payment-1", ORDER_ID, "DONE", 13_800L, "KRW", "2026-07-23T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "payment-1", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(tossClient.getPaymentByOrderId(ORDER_ID)).willReturn(payment);
        given(sessionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.empty());
        service.reconcile(eventId);

        verify(tossClient).getPaymentByOrderId(ORDER_ID);
        verify(ingestion).markProcessed(eventId);
        verifyNoInteractions(topUpTransaction);
    }

    @Test
    void approvedSixMonthWebhookIsAcknowledgedWithoutEntitlementSettlement() {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = session(BillingProductCode.PRO_SIX_MONTH, 41_400L);
        TossPaymentResponse payment = new TossPaymentResponse(
                "payment-six", ORDER_ID, "DONE", 41_400L, "KRW", "2026-07-23T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "payment-six", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(tossClient.getPaymentByOrderId(ORDER_ID)).willReturn(payment);
        given(sessionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.empty());

        service.reconcile(eventId);

        verify(ingestion).markProcessed(eventId);
        verifyNoInteractions(topUpTransaction);
    }

    @Test
    void foreignTransactionCausesCurrentSessionReviewWithoutMutatingForeignRow() {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        PaymentTransaction foreign = PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(UUID.randomUUID())
                .productCode(BillingProductCode.PRO_MONTHLY).status(PaymentTransactionStatus.CREATED)
                .amountKrw(13_800L).currency("KRW").providerOrderId(ORDER_ID)
                .idempotencyKey(ORDER_ID).statusChangedAt(java.time.LocalDateTime.now()).build();
        TossPaymentResponse payment = new TossPaymentResponse(
                "payment-1", ORDER_ID, "DONE", 13_800L, "KRW", "2026-07-23T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "payment-1", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(tossClient.getPaymentByOrderId(ORDER_ID)).willReturn(payment);
        given(sessionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(foreign));

        service.reconcile(eventId);

        verify(ingestion).markSessionReviewRequired(SESSION_ID, "PAYMENT_TRANSACTION_MISMATCH");
        verify(ingestion).markReviewRequired(eventId, "PAYMENT_TRANSACTION_MISMATCH");
        verifyNoInteractions(topUpTransaction);
        assertThat(foreign.getStatus()).isEqualTo(PaymentTransactionStatus.CREATED);
    }

    @ParameterizedTest
    @EnumSource(value = BillingProductCode.class, names = {"TOP_UP_7000", "SERVICE_PASS_7000"})
    void createdTopUpProductClaimsBeforeSettlementWhenBrowserCallbackWasLost(BillingProductCode product) {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = BillingCheckoutSession.builder().checkoutSessionId(SESSION_ID).userId(USER_ID)
                .productCode(product).flow(BillingFlow.ONE_TIME_PAYMENT).provider("TOSS")
                .customerKey("customer").providerOrderId(ORDER_ID).amountKrw(9_900L).currency("KRW")
                .idempotencyKey("idempotency").status(BillingCheckoutStatus.CREATED)
                .expiresAt(java.time.LocalDateTime.now().plusMinutes(10)).build();
        TossPaymentResponse payment = new TossPaymentResponse(
                "payment-topup", ORDER_ID, "DONE", 9_900L, "KRW", "2026-07-23T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "payment-topup", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(tossClient.getPaymentByOrderId(ORDER_ID)).willReturn(payment);
        given(sessionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));
        given(transactionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.empty());
        given(topUpTransaction.claimBillingPayment(eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(9_900L), any()))
                .willReturn(new TopUpPurchaseTransactionService.OneTimeClaim(
                        TopUpPurchaseTransactionService.OneTimeOutcome.CLAIMED, SESSION_ID,
                        UUID.randomUUID(), UUID.randomUUID(), 0L));
        given(topUpTransaction.settleBillingPayment(eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID),
                eq(9_900L), eq(payment), any()))
                .willReturn(new TopUpPurchaseTransactionService.OneTimeSettlement(
                        TopUpPurchaseTransactionService.OneTimeOutcome.PAID, SESSION_ID,
                        UUID.randomUUID(), UUID.randomUUID(), 7_000L));

        service.reconcile(eventId);

        verify(topUpTransaction).claimBillingPayment(eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID), eq(9_900L), any());
        verify(topUpTransaction).settleBillingPayment(eq(USER_ID), eq(SESSION_ID), eq(ORDER_ID),
                eq(9_900L), eq(payment), any());
        verify(ingestion).markProcessed(eventId);
    }

    @Test
    void conflictingWebhookPaymentKeyIsReviewWithoutSettlement() {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = session(BillingProductCode.PRO_MONTHLY);
        TossPaymentResponse payment = new TossPaymentResponse(
                "provider-key", ORDER_ID, "DONE", 13_800L, "KRW", "2026-07-23T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "different-key", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(tossClient.getPaymentByOrderId(ORDER_ID)).willReturn(payment);
        given(sessionRepository.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));

        service.reconcile(eventId);

        verify(ingestion).markSessionReviewRequired(SESSION_ID, "PAYMENT_RESPONSE_MISMATCH");
        verifyNoInteractions(topUpTransaction);
    }

    @Test
    void unsupportedEventIsAcknowledgedWithoutProviderQueryOrMutation() {
        UUID eventId = UUID.randomUUID();
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "UNKNOWN_EVENT", null, null, null, new ObjectMapper().createObjectNode()));

        service.reconcile(eventId);

        verify(ingestion).markProcessed(eventId);
        verifyNoInteractions(tossClient, sessionRepository, transactionRepository,
                topUpTransaction);
    }

    private BillingCheckoutSession session(BillingProductCode product) {
        return session(product, 13_800L);
    }

    private BillingCheckoutSession session(BillingProductCode product, long amount) {
        return BillingCheckoutSession.builder().checkoutSessionId(SESSION_ID).userId(USER_ID)
                .productCode(product).flow(BillingFlow.BILLING_AUTH).provider("TOSS")
                .customerKey("customer").providerOrderId(ORDER_ID).amountKrw(amount).currency("KRW")
                .idempotencyKey("idempotency").status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(java.time.LocalDateTime.now()).build();
    }
}
