package com.java.bukae.user.service.subscription;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.billing.*;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class SubscriptionRefundTransactionServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final LocalDateTime PAID_AT = LocalDateTime.of(2026, 9, 1, 10, 0);
    private static final LocalDateTime SERVICE_END = LocalDateTime.of(2026, 10, 1, 10, 0);

    @Test
    void fullRefundUsesPaidTransactionAmountForMonthlySubscription() {
        Harness h = harness(ProductCode.PRO_MONTHLY, BillingProductCode.PRO_MONTHLY, 15_900L);

        SubscriptionRefundPreparation result = h.service.prepare(
                USER_ID, SUBSCRIPTION_ID, PAID_AT.plusDays(1));

        assertThat(result.amountKrw()).isEqualTo(15_900L);
        assertThat(h.subscription.getRefundAmountKrw()).isEqualTo(15_900L);
        assertThat(h.subscription.getStatus()).isEqualTo(SubscriptionStatus.REFUND_PENDING);
    }

    @Test
    void refundAtNextBillingTimestampIsRejected() {
        Harness h = harness(ProductCode.PRO_MONTHLY, BillingProductCode.PRO_MONTHLY, 15_900L);

        assertThatThrownBy(() -> h.service.prepare(USER_ID, SUBSCRIPTION_ID, SERVICE_END))
                .isInstanceOf(BusinessException.class);
        verifyNoInteractions(h.planAccessService);
    }

    @Test
    void usageAtPaidTimestampRejectsRefund() {
        Harness h = harness(ProductCode.PRO_SIX_MONTH, BillingProductCode.PRO_SIX_MONTH, 59_400L);
        when(h.planAccessService.hasRefundDisqualifyingUse(SUBSCRIPTION_ID, PAID_AT)).thenReturn(true);

        assertThatThrownBy(() -> h.service.prepare(USER_ID, SUBSCRIPTION_ID, PAID_AT))
                .isInstanceOf(BusinessException.class);
        assertThat(h.subscription.getRefundAttemptId()).isNull();
    }

    @Test
    void prepareLocksSubscriptionThenPaymentBeforeUsageCheck() {
        Harness h = harness(ProductCode.PRO_MONTHLY, BillingProductCode.PRO_MONTHLY, 15_900L);

        h.service.prepare(USER_ID, SUBSCRIPTION_ID, PAID_AT.plusHours(1));

        InOrder order = inOrder(h.fence, h.subscriptions, h.payments, h.planAccessService);
        order.verify(h.fence).requireActiveForAccountMutation(USER_ID);
        order.verify(h.subscriptions).findByIdForUpdate(SUBSCRIPTION_ID);
        order.verify(h.payments).findBySubscriptionAndStatusAndOriginForUpdate(
                eq(SUBSCRIPTION_ID), eq(PaymentTransactionStatus.PAID), eq(PaymentOrigin.PG), any());
        order.verify(h.planAccessService).hasRefundDisqualifyingUse(SUBSCRIPTION_ID, PAID_AT);
    }

    @Test
    void providerSuccessCompletionMarksPaymentTransactionRefunded() {
        Harness h = harness(ProductCode.PRO_MONTHLY, BillingProductCode.PRO_MONTHLY, 15_900L);
        UUID attemptId = UUID.randomUUID();
        h.subscription.prepareRefund(attemptId, 15_900L, PAID_AT.plusHours(1));
        h.subscription.markRefundProviderCallStarted();
        h.subscription.recordRefundProviderStatus(SubscriptionRefundProviderStatus.SUCCEEDED, "DONE");
        when(h.subscriptions.findUserIdBySubscriptionId(SUBSCRIPTION_ID)).thenReturn(Optional.of(USER_ID));

        Subscription result = h.service.complete(SUBSCRIPTION_ID, attemptId, PAID_AT.plusHours(2));

        assertThat(result.getStatus()).isEqualTo(SubscriptionStatus.REFUNDED);
        assertThat(h.payment.getStatus()).isEqualTo(PaymentTransactionStatus.REFUNDED);
        verify(h.notifications).refundCompleted(
                result, h.payment.getPaymentTransactionId(), 15_900L);

        reset(h.notifications);
        when(h.payments.findBySubscriptionAndStatusAndOriginForUpdate(
                eq(SUBSCRIPTION_ID), eq(PaymentTransactionStatus.REFUNDED), eq(PaymentOrigin.PG), any()))
                .thenReturn(java.util.List.of(h.payment));
        h.service.complete(SUBSCRIPTION_ID, attemptId, PAID_AT.plusHours(3));

        verifyNoInteractions(h.notifications);
    }

    private Harness harness(ProductCode productCode, BillingProductCode billingProductCode, long amount) {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        PaymentTransactionRepository payments = mock(PaymentTransactionRepository.class);
        PlanAccessService planAccessService = mock(PlanAccessService.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        Subscription subscription = Subscription.builder()
                .subscriptionId(SUBSCRIPTION_ID).userId(USER_ID).productCode(productCode)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(PAID_AT).serviceEndAt(SERVICE_END)
                .totalPriceKrw(amount).termMonths(productCode == ProductCode.PRO_MONTHLY ? 1 : 6)
                .policyVersion("unlimited-v1").build();
        PaymentTransaction payment = PaymentTransaction.builder()
                .paymentTransactionId(UUID.randomUUID()).userId(USER_ID).productCode(billingProductCode)
                .status(PaymentTransactionStatus.PAID).paymentOrigin(PaymentOrigin.PG)
                .amountKrw(amount).currency("KRW").idempotencyKey("idem").providerOrderId("order")
                .paymentReference("payment-key").subscriptionId(SUBSCRIPTION_ID).paidAt(PAID_AT)
                .statusChangedAt(PAID_AT).build();
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(subscription));
        when(payments.findBySubscriptionAndStatusAndOriginForUpdate(
                eq(SUBSCRIPTION_ID), eq(PaymentTransactionStatus.PAID), eq(PaymentOrigin.PG), any()))
                .thenReturn(java.util.List.of(payment));
        SubscriptionRefundTransactionService service = new SubscriptionRefundTransactionService(
                subscriptions, payments, planAccessService, fence, attempts, notifications);
        return new Harness(service, subscription, payment, subscriptions, payments,
                planAccessService, fence, notifications);
    }

    private record Harness(
            SubscriptionRefundTransactionService service,
            Subscription subscription,
            PaymentTransaction payment,
            SubscriptionRepository subscriptions,
            PaymentTransactionRepository payments,
            PlanAccessService planAccessService,
            AccountLifecycleFence fence,
            BillingNotificationService notifications) {
    }
}
