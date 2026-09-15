package com.java.bukae.user.service.billing;

import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

class BillingTransactionQueryServiceTest {
    @Test
    void completedSubscriptionRefundUsesRefundedPaymentState() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        UUID paymentId = UUID.randomUUID();
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        LocalDateTime paidAt = LocalDateTime.of(2026, 9, 1, 10, 0);
        PaymentTransaction payment = PaymentTransaction.builder().paymentTransactionId(paymentId).userId(userId)
                .productCode(BillingProductCode.PRO_MONTHLY).status(PaymentTransactionStatus.REFUNDED)
                .paymentOrigin(PaymentOrigin.PG).amountKrw(15_900L).currency("KRW")
                .idempotencyKey("idem").subscriptionId(subscriptionId).paidAt(paidAt)
                .statusChangedAt(paidAt.plusDays(1)).build();
        Subscription subscription = Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(paidAt).serviceEndAt(paidAt.plusMonths(1)).totalPriceKrw(15_900L)
                .termMonths(1).policyVersion("unlimited-v1").build();
        UUID attemptId = UUID.randomUUID();
        subscription.prepareRefund(attemptId, 15_900L, paidAt.plusHours(1));
        subscription.markRefundProviderCallStarted();
        subscription.recordRefundProviderStatus(SubscriptionRefundProviderStatus.SUCCEEDED, "DONE");
        subscription.completeRefund(paidAt.plusDays(1));
        when(payments.findByPaymentTransactionIdAndUserId(paymentId, userId)).thenReturn(Optional.of(payment));
        when(subscriptions.findById(subscriptionId)).thenReturn(Optional.of(subscription));

        var detail = new BillingTransactionQueryService(payments, subscriptions)
                .getTransaction(userId, paymentId);

        assertThat(detail.status()).isEqualTo(PaymentTransactionStatus.REFUNDED);
        assertThat(detail.refundStatus()).isEqualTo(BillingRefundStatus.COMPLETED);
        assertThat(detail.refundedAmountKrw()).isEqualTo(15_900L);
        assertThat(detail.remainingAmountKrw()).isZero();
    }
}
