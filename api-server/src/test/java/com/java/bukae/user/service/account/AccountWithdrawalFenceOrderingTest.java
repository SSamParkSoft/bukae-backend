package com.java.bukae.user.service.account;

import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.billing.*;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.plan.PlanAccessService;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.subscription.SubscriptionRefundTransactionService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;

class AccountWithdrawalFenceOrderingTest {
    @Test
    void subscriptionRefundReadsOwnerThenFencesBeforeSubscriptionRowLock() {
        UUID subscriptionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        Subscription subscription = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.REFUND_PENDING)
                .serviceStartAt(LocalDateTime.now().minusDays(1))
                .serviceEndAt(LocalDateTime.now().plusDays(1))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1")
                .refundAttemptId(attemptId).refundAmountKrw(15_900L)
                .refundProviderStatus(SubscriptionRefundProviderStatus.PREPARED).build();
        when(subscriptions.findUserIdBySubscriptionId(subscriptionId)).thenReturn(Optional.of(userId));
        when(subscriptions.findByIdForUpdate(subscriptionId)).thenReturn(Optional.of(subscription));
        SubscriptionRefundTransactionService service = new SubscriptionRefundTransactionService(
                subscriptions, mock(PaymentTransactionRepository.class), mock(PlanAccessService.class), fence,
                mock(BillingRenewalAttemptRepository.class), mock(BillingNotificationService.class));

        service.prepare(subscriptionId, LocalDateTime.now());

        InOrder order = inOrder(subscriptions, fence);
        order.verify(subscriptions).findUserIdBySubscriptionId(subscriptionId);
        order.verify(fence).requireActiveForAccountMutation(userId);
        order.verify(subscriptions).findByIdForUpdate(subscriptionId);
    }
}
