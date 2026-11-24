package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.billing.BillingNotificationService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SubscriptionCancellationServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 23, 12, 0);

    @Test
    void cancelNotifiesAfterSchedulingCancellation() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        Subscription source = source();
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        SubscriptionCancellationService service = new SubscriptionCancellationService(
                subscriptions, attempts, fence,
                Clock.fixed(Instant.parse("2026-07-23T03:00:00Z"), ApplicationClockConfig.SEOUL_ZONE),
                notifications);

        service.cancel(USER_ID, SUBSCRIPTION_ID);

        verify(notifications).cancellationRequested(source);
    }

    @Test
    void cancelRefusesRenewalInFlightAfterAccountFenceAndSubscriptionLock() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        Subscription source = source();
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        when(attempts.existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any()))
                .thenReturn(true);

        SubscriptionCancellationService service = new SubscriptionCancellationService(
                subscriptions, attempts, fence,
                Clock.fixed(Instant.parse("2026-07-23T03:00:00Z"), ApplicationClockConfig.SEOUL_ZONE),
                notifications);

        assertThatThrownBy(() -> service.cancel(USER_ID, SUBSCRIPTION_ID))
                .isInstanceOf(BusinessException.class);
        verify(fence).requireActiveForAccountMutation(USER_ID);
        verify(subscriptions).findByIdForUpdate(SUBSCRIPTION_ID);
        verify(attempts).existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any());
        verifyNoMoreInteractions(subscriptions);
        org.assertj.core.api.Assertions.assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void resumeUsesAdvisoryOnlyAccountFenceBeforeSubscriptionLock() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        Subscription source = source();
        source.scheduleCancellation(NOW.minusMinutes(1));
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));

        SubscriptionCancellationService service = new SubscriptionCancellationService(
                subscriptions, attempts, fence,
                Clock.fixed(Instant.parse("2026-07-23T03:00:00Z"), ApplicationClockConfig.SEOUL_ZONE),
                notifications);

        service.resume(USER_ID, SUBSCRIPTION_ID);

        verify(fence).requireActiveForAccountMutation(USER_ID);
        verify(fence, never()).lockActive(USER_ID);
        verify(subscriptions).findByIdForUpdate(SUBSCRIPTION_ID);
        org.assertj.core.api.Assertions.assertThat(source.getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
    }

    @Test
    void cancelAndResumeDuringGiftPreserveTheOriginalPaidEnd() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        Subscription source = source();
        LocalDateTime paidEnd = source.getServiceEndAt();
        LocalDateTime giftEnd = paidEnd.plusDays(30);
        source.deferRenewalUntil(giftEnd);
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        Clock duringGift = Clock.fixed(paidEnd.plusDays(1).atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant(),
                ApplicationClockConfig.SEOUL_ZONE);
        SubscriptionCancellationService service = new SubscriptionCancellationService(subscriptions,
                mock(BillingRenewalAttemptRepository.class), mock(AccountLifecycleFence.class), duringGift,
                mock(BillingNotificationService.class));

        assertThat(service.cancel(USER_ID, SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        assertThat(service.resume(USER_ID, SUBSCRIPTION_ID).getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(source.getServiceEndAt()).isEqualTo(paidEnd);
        assertThat(source.effectiveServiceEndAt()).isEqualTo(giftEnd);
    }

    @Test
    void cancelIsIdempotentForScheduledSubscriptionEvenWithStaleRenewalReview() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
        BillingNotificationService notifications = mock(BillingNotificationService.class);
        Subscription source = source();
        source.scheduleCancellation(NOW.minusMinutes(1));
        when(subscriptions.findLatestCancellableByUserIdForUpdate(USER_ID)).thenReturn(Optional.of(source));
        when(subscriptions.findByIdForUpdate(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        when(attempts.existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any()))
                .thenReturn(true);
        SubscriptionCancellationService service = new SubscriptionCancellationService(
                subscriptions, attempts, fence,
                Clock.fixed(Instant.parse("2026-07-23T03:00:00Z"), ApplicationClockConfig.SEOUL_ZONE),
                notifications);

        org.assertj.core.api.Assertions.assertThat(service.cancel(USER_ID)).isSameAs(source);
        org.assertj.core.api.Assertions.assertThat(service.cancel(USER_ID, SUBSCRIPTION_ID)).isSameAs(source);

        verify(attempts, never()).existsBySourceSubscriptionIdAndStatusIn(any(), any());
        verifyNoInteractions(notifications);
    }

    private Subscription source() {
        return Subscription.builder()
                .subscriptionId(SUBSCRIPTION_ID).userId(USER_ID).productCode(ProductCode.PRO_MONTHLY)
                .status(SubscriptionStatus.ACTIVE)
                .serviceStartAt(NOW.minusMonths(1)).serviceEndAt(NOW.plusDays(1))
                .totalPriceKrw(15_900L).termMonths(1).policyVersion("unlimited-v1").build();
    }
}
