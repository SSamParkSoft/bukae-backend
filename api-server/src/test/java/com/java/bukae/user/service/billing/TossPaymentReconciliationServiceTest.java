package com.java.bukae.user.service.billing;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.repository.billing.*;
import com.java.bukae.user.service.payment.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.*;

class TossPaymentReconciliationServiceTest {
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID USER_ID = UUID.randomUUID();
    private static final String ORDER_ID = "order-reconcile";
    private TossWebhookIngestionService ingestion;
    private TossPaymentsClient toss;
    private BillingCheckoutSessionRepository sessions;
    private PaymentTransactionRepository payments;
    private TossPaymentReconciliationService service;

    @BeforeEach
    void setUp() {
        ingestion = mock(TossWebhookIngestionService.class);
        toss = mock(TossPaymentsClient.class);
        sessions = mock(BillingCheckoutSessionRepository.class);
        payments = mock(PaymentTransactionRepository.class);
        service = new TossPaymentReconciliationService(ingestion, toss, sessions, payments);
    }

    @Test
    void billingDeletedRequiresManualReview() {
        UUID eventId = UUID.randomUUID();
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "BILLING_DELETED", null, null, null,
                new ObjectMapper().createObjectNode()));

        service.reconcile(eventId);

        verify(ingestion).markReviewRequired(eventId, "BILLING_DELETED_MANUAL_RECONCILIATION");
        verifyNoInteractions(toss, sessions, payments);
    }

    @Test
    void subscriptionPaymentWebhookNeverCreatesEntitlement() {
        UUID eventId = UUID.randomUUID();
        BillingCheckoutSession session = session();
        TossPaymentResponse response = new TossPaymentResponse(
                "payment-key", ORDER_ID, "DONE", 15_900L, "KRW", "2026-09-01T00:00:00Z", null);
        given(ingestion.claimForProcessing(eventId)).willReturn(new TossWebhookIngestionService.EventClaim(
                eventId, "PAYMENT_STATUS_CHANGED", "payment-key", ORDER_ID, "DONE",
                new ObjectMapper().createObjectNode()));
        given(toss.getPaymentByOrderId(ORDER_ID)).willReturn(response);
        given(sessions.findByProviderOrderId(ORDER_ID)).willReturn(Optional.of(session));
        given(payments.findByProviderOrderId(ORDER_ID)).willReturn(Optional.empty());

        service.reconcile(eventId);

        verify(ingestion).markProcessed(eventId);
        verify(payments).findByProviderOrderId(ORDER_ID);
        verifyNoMoreInteractions(payments);
    }

    private BillingCheckoutSession session() {
        return BillingCheckoutSession.builder().checkoutSessionId(SESSION_ID).userId(USER_ID)
                .productCode(BillingProductCode.PRO_MONTHLY).flow(BillingFlow.BILLING_AUTH)
                .provider("TOSS").customerKey("customer").providerOrderId(ORDER_ID)
                .amountKrw(15_900L).currency("KRW").idempotencyKey("idem")
                .status(BillingCheckoutStatus.CONFIRMING)
                .expiresAt(LocalDateTime.of(2026, 9, 2, 0, 0)).build();
    }
}
