package com.java.bukae.user.service.account;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.UserCredit;
import com.java.bukae.user.entity.purchase.TopUpPurchase;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionRefundProviderStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.credit.CreditAllocationRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.credit.CreditHistoryRepository;
import com.java.bukae.user.repository.credit.UserCreditRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import com.java.bukae.user.service.credit.BetaCreditGrantService;
import com.java.bukae.user.service.credit.CreditLedgerService;
import com.java.bukae.user.service.credit.CreditReservationService;
import com.java.bukae.user.service.purchase.TopUpEligibilityService;
import com.java.bukae.user.service.purchase.TopUpPurchaseTransactionService;
import com.java.bukae.user.service.subscription.SubscriptionPeriodUsageFence;
import com.java.bukae.user.service.subscription.SubscriptionRefundPolicy;
import com.java.bukae.user.service.subscription.SubscriptionRefundTransactionService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AccountWithdrawalFenceOrderingTest {

    @Test
    void topUpRefund_allowsOwnerReadButFencesBeforePurchaseRowLock() {
        UUID purchaseId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        TopUpPurchaseRepository purchases = mock(TopUpPurchaseRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        TopUpEligibilityService eligibility = mock(TopUpEligibilityService.class);
        CreditEventRepository events = mock(CreditEventRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        TopUpPurchase purchase = TopUpPurchase.builder()
                .purchaseId(purchaseId).userId(userId).qualifyingSubscriptionId(UUID.randomUUID())
                .status(TopUpPurchaseStatus.REFUND_PENDING).policyVersion("v1")
                .priceKrw(10_000L).creditAmount(7_000L).idempotencyKey("topup-order")
                .paymentReference("payment").refundAttemptId(attemptId).build();
        when(purchases.findById(purchaseId)).thenReturn(Optional.of(purchase));
        when(purchases.findByIdForUpdate(purchaseId)).thenReturn(Optional.of(purchase));
        when(events.findByIdempotencyKey(any())).thenReturn(Optional.of(mock(CreditEvent.class)));

        TopUpPurchaseTransactionService service = new TopUpPurchaseTransactionService(
                purchases, subscriptions, eligibility, events, ledger, fence,
                mock(BillingCheckoutSessionRepository.class), mock(PaymentTransactionRepository.class),
                Clock.systemUTC());
        service.prepareRefund(purchaseId, "payment", LocalDateTime.now());

        InOrder order = inOrder(purchases, fence);
        order.verify(purchases).findById(purchaseId);
        order.verify(fence).lockActive(userId);
        order.verify(purchases).findByIdForUpdate(purchaseId);
    }

    @Test
    void subscriptionRefund_allowsOwnerReadButFencesBeforeSubscriptionRowLock() {
        UUID subscriptionId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        CreditLedgerService ledger = mock(CreditLedgerService.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        Subscription subscription = Subscription.builder()
                .subscriptionId(subscriptionId).userId(userId).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.REFUND_PENDING)
                .serviceStartAt(LocalDateTime.now().minusDays(1)).serviceEndAt(LocalDateTime.now().plusDays(1))
                .totalPriceKrw(13_800L).monthlyCredits(7_000L).termMonths(1).periodCount(1)
                .refundPerPeriodKrw(13_800L).policyVersion("v1")
                .refundAttemptId(attemptId).refundAmountKrw(13_800L)
                .refundProviderStatus(SubscriptionRefundProviderStatus.PREPARED).build();
        when(subscriptions.findById(subscriptionId)).thenReturn(Optional.of(subscription));
        when(subscriptions.findByIdForUpdate(subscriptionId)).thenReturn(Optional.of(subscription));
        when(periods.findBySubscriptionIdForUpdate(subscriptionId)).thenReturn(List.of());

        SubscriptionRefundTransactionService service = new SubscriptionRefundTransactionService(
                subscriptions, periods, ledger, policy, fence, mock(BillingRenewalAttemptRepository.class));
        service.prepare(subscriptionId, LocalDateTime.now());

        InOrder order = inOrder(subscriptions, fence);
        order.verify(subscriptions).findById(subscriptionId);
        order.verify(fence).requireActiveForAccountMutation(userId);
        order.verify(subscriptions).findByIdForUpdate(subscriptionId);
    }

    @Test
    void creditReservation_fencesBeforeGrantWalletAndEventLocks() {
        UUID userId = UUID.randomUUID();
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BetaCreditGrantService grant = mock(BetaCreditGrantService.class);
        UserCredit wallet = mock(UserCredit.class);
        UserCreditRepository wallets = mock(UserCreditRepository.class);
        CreditBucketRepository buckets = mock(CreditBucketRepository.class);
        CreditEventRepository events = mock(CreditEventRepository.class);
        CreditAllocationRepository allocations = mock(CreditAllocationRepository.class);
        CreditHistoryRepository history = mock(CreditHistoryRepository.class);
        SubscriptionPeriodUsageFence usageFence = mock(SubscriptionPeriodUsageFence.class);
        when(grant.ensureGranted(userId)).thenReturn(wallet);
        when(events.findByIdempotencyKey("reservation-order")).thenReturn(Optional.empty());
        when(buckets.findAvailableForUpdate(eq(userId), any())).thenReturn(List.of());

        CreditReservationService service = new CreditReservationService(
                grant, wallets, buckets, events, allocations, history, usageFence, fence);
        assertThatThrownBy(() -> service.reserve(
                userId, 1L, "reservation-order", UUID.randomUUID(), "ordering"))
                .isInstanceOf(RuntimeException.class);

        InOrder order = inOrder(fence, grant, events);
        order.verify(fence).lockActive(userId);
        order.verify(grant).ensureGranted(userId);
        order.verify(events).lockIdempotencyKey("reservation-order");
    }
}
