package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.billing.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubscriptionRefundQuoteServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 7, 1, 10, 0);

    @Test
    void monthlyUnusedPaymentReturnsFullAmount() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        PlanAccessService planAccessService = mock(PlanAccessService.class);
        SubscriptionRefundPort refundPort = mock(SubscriptionRefundPort.class);
        when(subscriptions.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription()));
        when(refundPort.enabled()).thenReturn(true);
        when(payments.findTopBySubscriptionIdAndStatusAndPaymentOriginOrderByPaidAtDesc(
                SUBSCRIPTION_ID, PaymentTransactionStatus.PAID, PaymentOrigin.PG))
                .thenReturn(Optional.of(payment()));

        SubscriptionRefundQuoteResponse quote = new SubscriptionRefundQuoteService(
                subscriptions, payments, attempts, planAccessService, refundPort,
                Clock.fixed(Instant.parse("2026-07-10T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE))
                .quote(USER_ID, SUBSCRIPTION_ID);

        assertThat(quote).isEqualTo(new SubscriptionRefundQuoteResponse(true, 15_900L, null));
        verify(planAccessService).hasRefundDisqualifyingUse(SUBSCRIPTION_ID, PAID_AT);
    }

    private Subscription subscription() {
        return Subscription.builder().subscriptionId(SUBSCRIPTION_ID).userId(USER_ID)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(PAID_AT).serviceEndAt(PAID_AT.plusMonths(1))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build();
    }

    private PaymentTransaction payment() {
        return PaymentTransaction.builder().paymentTransactionId(UUID.randomUUID()).userId(USER_ID)
                .productCode(BillingProductCode.PRO_MONTHLY).status(PaymentTransactionStatus.PAID)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(15_900L).currency("KRW")
                .idempotencyKey("idem").paymentReference("payment-key").providerOrderId("order")
                .subscriptionId(SUBSCRIPTION_ID).paidAt(PAID_AT).statusChangedAt(PAID_AT).build();
    }
}
