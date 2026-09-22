package com.java.bukae.user.service.billing;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.repository.billing.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class TossSubscriptionSettlementTransactionServiceTest {
    @Test
    void monthlySettlementCreatesSubscriptionAndPaymentWithoutCreditGrant() {
        UUID userId = UUID.randomUUID();
        UUID sessionId = UUID.randomUUID();
        BillingCheckoutSessionRepository sessions = mock(BillingCheckoutSessionRepository.class);
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        BillingCheckoutSession session = BillingCheckoutSession.builder()
                .checkoutSessionId(sessionId).userId(userId).productCode(BillingProductCode.PRO_MONTHLY)
                .flow(BillingFlow.BILLING_AUTH).provider("TOSS").customerKey("customer")
                .providerOrderId("order").amountKrw(15_900L).currency("KRW").idempotencyKey("idem")
                .status(BillingCheckoutStatus.CONFIRMING).expiresAt(LocalDateTime.of(2026, 9, 2, 0, 0)).build();
        when(sessions.findByIdForUpdate(sessionId)).thenReturn(Optional.of(session));
        when(payments.findByProviderOrderIdForUpdate("order")).thenReturn(Optional.empty());
        when(payments.findByIdempotencyKeyForUpdate("order")).thenReturn(Optional.empty());
        when(payments.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(subscriptions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        TossSubscriptionSettlementTransactionService service = new TossSubscriptionSettlementTransactionService(
                sessions, payments, subscriptions, new SubscriptionProductCatalog(), fence,
                Clock.fixed(Instant.parse("2026-09-01T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE),
                notifications);

        TossSubscriptionSettlementTransactionService.SettlementResult result = service.settle(
                userId, sessionId, new ApprovedPayment("payment-key", "order", 15_900L, "KRW", null,
                        Instant.parse("2026-09-01T01:00:00Z")));

        assertThat(result.status()).isEqualTo(TossSubscriptionSettlementTransactionService.SettlementStatus.PAID);
        assertThat(result.subscriptionId()).isNotNull();
        assertThat(session.getStatus()).isEqualTo(BillingCheckoutStatus.PAID);
        verify(subscriptions).save(argThat(subscription -> subscription.getTermMonths() == 1
                && subscription.getPolicyVersion().equals("unlimited-v1")));
        verify(notifications).subscriptionStarted(any(Subscription.class), eq(result.paymentTransactionId()));

        var transactionCaptor = org.mockito.ArgumentCaptor.forClass(PaymentTransaction.class);
        verify(payments).save(transactionCaptor.capture());
        reset(notifications);
        when(payments.findByProviderOrderIdForUpdate("order"))
                .thenReturn(Optional.of(transactionCaptor.getValue()));

        service.settle(userId, sessionId, new ApprovedPayment(
                "payment-key", "order", 15_900L, "KRW", null,
                Instant.parse("2026-09-01T01:00:00Z")));

        verifyNoInteractions(notifications);
    }
}
