package com.java.bukae.user.service.billing;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.payment.*;
import com.java.bukae.user.service.subscription.*;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class ManualSubscriptionPurchaseServiceTest {
    @Test
    void purchaseSettlesSubscriptionWithoutCreditGrant() {
        UUID userId = UUID.randomUUID();
        UUID subscriptionId = UUID.randomUUID();
        PaymentTransactionRepository transactions = mock(PaymentTransactionRepository.class);
        PaymentPort paymentPort = mock(PaymentPort.class);
        ManualPaymentAdapter adapter = mock(ManualPaymentAdapter.class);
        LocalSubscriptionActivationService activation = mock(LocalSubscriptionActivationService.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        when(transactions.findByIdempotencyKeyForUpdate("purchase-1")).thenReturn(Optional.empty());
        when(transactions.save(any())).thenAnswer(invocation -> invocation.getArgument(0));
        when(paymentPort.initialize(any(), eq(15_900L))).thenReturn("manual-payment");
        when(paymentPort.status("manual-payment")).thenReturn(new PaymentSnapshot(
                PaymentStatus.PAID, 15_900L, "KRW"));
        Subscription subscription = Subscription.builder().subscriptionId(subscriptionId).userId(userId)
                .productCode(ProductCode.PRO_MONTHLY).status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(java.time.LocalDateTime.now()).serviceEndAt(java.time.LocalDateTime.now().plusMonths(1))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build();
        when(activation.activate(userId, ProductCode.PRO_MONTHLY))
                .thenReturn(new SubscriptionActivationResult(subscription));
        ManualSubscriptionPurchaseService service = new ManualSubscriptionPurchaseService(
                new BillingProperties(true, "manual"), new SubscriptionProductCatalog(), transactions,
                paymentPort, adapter, activation,
                Clock.fixed(Instant.parse("2026-07-15T04:00:00Z"), ZoneId.of("Asia/Seoul")), fence,
                notifications, mock(ProGiftGrantRepository.class));

        var response = service.purchase(userId, ProductCode.PRO_MONTHLY, "purchase-1");

        assertThat(response.subscriptionId()).isEqualTo(subscriptionId);
        assertThat(response.status()).isEqualTo(PaymentTransactionStatus.PAID);
        assertThat(response.amountKrw()).isEqualTo(15_900L);
        verify(notifications).subscriptionStarted(eq(subscription), eq(response.paymentTransactionId()));

        var transactionCaptor = org.mockito.ArgumentCaptor.forClass(PaymentTransaction.class);
        verify(transactions).save(transactionCaptor.capture());
        reset(notifications);
        when(transactions.findByIdempotencyKeyForUpdate("purchase-1"))
                .thenReturn(Optional.of(transactionCaptor.getValue()));

        service.purchase(userId, ProductCode.PRO_MONTHLY, "purchase-1");

        verifyNoInteractions(notifications);
    }
}
