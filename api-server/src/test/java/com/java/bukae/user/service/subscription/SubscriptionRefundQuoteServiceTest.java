package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import com.java.bukae.user.entity.subscription.SubscriptionPeriodStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.payment.SubscriptionRefundPort;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

class SubscriptionRefundQuoteServiceTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 23, 16, 0);

    @Test
    void eligibleQuoteUsesPolicyAmountWithoutMutation() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        SubscriptionRefundPort refundPort = mock(SubscriptionRefundPort.class);
        Subscription source = source(SubscriptionStatus.ACTIVE);
        SubscriptionPeriod future = period(1, NOW.plusDays(1), NOW.plusMonths(1), 6900L);
        when(subscriptions.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        when(refundPort.enabled()).thenReturn(true);
        when(attempts.existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any())).thenReturn(false);
        when(periods.findBySubscriptionIdOrderByPeriodIndex(SUBSCRIPTION_ID)).thenReturn(List.of(future));
        when(policy.calculate(eq(List.of(future)), eq(NOW), any()))
                .thenReturn(new SubscriptionRefundPolicy.Decision(List.of(future), 6900L));

        SubscriptionRefundQuoteResponse quote = service(subscriptions, periods, attempts, policy, refundPort)
                .quote(USER_ID, SUBSCRIPTION_ID);

        assertThat(quote).isEqualTo(new SubscriptionRefundQuoteResponse(true, 6900L, null));
        verify(periods, never()).findBySubscriptionIdForUpdate(any());
    }

    @Test
    void ineligibleQuoteReturnsSafeReasonForActivePeriodReservation() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        SubscriptionRefundPort refundPort = mock(SubscriptionRefundPort.class);
        Subscription source = source(SubscriptionStatus.CANCEL_SCHEDULED);
        SubscriptionPeriod current = period(1, NOW.minusDays(1), NOW.plusDays(1), 6900L);
        when(subscriptions.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(source));
        when(refundPort.enabled()).thenReturn(true);
        when(attempts.existsBySourceSubscriptionIdAndStatusIn(eq(SUBSCRIPTION_ID), any())).thenReturn(false);
        when(periods.findBySubscriptionIdOrderByPeriodIndex(SUBSCRIPTION_ID)).thenReturn(List.of(current));
        when(periods.existsOutstandingPlanReservation(USER_ID, SUBSCRIPTION_ID, current.getSubscriptionPeriodId()))
                .thenReturn(true);

        SubscriptionRefundQuoteResponse quote = service(subscriptions, periods, attempts, policy, refundPort)
                .quote(USER_ID, SUBSCRIPTION_ID);

        assertThat(quote).isEqualTo(new SubscriptionRefundQuoteResponse(false, 0L,
                "CREDIT_RESERVATION_IN_PROGRESS"));
        verifyNoInteractions(policy);
        verify(periods, never()).findBySubscriptionIdForUpdate(any());
    }

    @Test
    void disabledProviderReturnsIneligibleBeforePolicyEvaluation() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        SubscriptionRefundPort refundPort = mock(SubscriptionRefundPort.class);
        when(refundPort.enabled()).thenReturn(false);
        when(subscriptions.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(source(SubscriptionStatus.ACTIVE)));

        SubscriptionRefundQuoteResponse quote = service(subscriptions, periods, attempts, policy, refundPort)
                .quote(USER_ID, SUBSCRIPTION_ID);

        assertThat(quote).isEqualTo(new SubscriptionRefundQuoteResponse(
                false, 0L, "REFUND_PROVIDER_UNAVAILABLE"));
        verify(subscriptions).findById(SUBSCRIPTION_ID);
        verifyNoInteractions(periods, attempts, policy);
    }

    @Test
    void foreignSubscriptionIsHiddenAsNotFound() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        BillingRenewalAttemptRepository attempts = mock(BillingRenewalAttemptRepository.class);
        SubscriptionRefundPolicy policy = mock(SubscriptionRefundPolicy.class);
        SubscriptionRefundPort refundPort = mock(SubscriptionRefundPort.class);
        when(refundPort.enabled()).thenReturn(true);
        when(subscriptions.findById(SUBSCRIPTION_ID)).thenReturn(Optional.of(Subscription.builder()
                .subscriptionId(SUBSCRIPTION_ID).userId(UUID.randomUUID()).productCode(ProductCode.PRO_SIX_MONTH)
                .status(SubscriptionStatus.ACTIVE).serviceStartAt(NOW.minusMonths(1))
                .serviceEndAt(NOW.plusMonths(5)).totalPriceKrw(41_400L).monthlyCredits(7_000L)
                .termMonths(6).periodCount(6).refundPerPeriodKrw(6_900L).policyVersion("v1").build()));

        assertThatThrownBy(() -> service(subscriptions, periods, attempts, policy, refundPort)
                .quote(USER_ID, SUBSCRIPTION_ID))
                .isInstanceOf(BusinessException.class)
                .extracting(error -> ((BusinessException) error).getErrorCode())
                .isEqualTo(ErrorCode.NOT_FOUND);
        verifyNoInteractions(periods, attempts, policy);
    }

    private SubscriptionRefundQuoteService service(
            SubscriptionRepository subscriptions,
            SubscriptionPeriodRepository periods,
            BillingRenewalAttemptRepository attempts,
            SubscriptionRefundPolicy policy,
            SubscriptionRefundPort refundPort) {
        return new SubscriptionRefundQuoteService(subscriptions, periods, attempts, policy, refundPort,
                Clock.fixed(Instant.parse("2026-07-23T07:00:00Z"), ApplicationClockConfig.SEOUL_ZONE));
    }

    private Subscription source(SubscriptionStatus status) {
        return Subscription.builder()
                .subscriptionId(SUBSCRIPTION_ID).userId(USER_ID).productCode(ProductCode.PRO_SIX_MONTH)
                .status(status).serviceStartAt(NOW.minusMonths(1)).serviceEndAt(NOW.plusMonths(5))
                .totalPriceKrw(41_400L).monthlyCredits(7_000L).termMonths(6).periodCount(6)
                .refundPerPeriodKrw(6_900L).policyVersion("v1").build();
    }

    private SubscriptionPeriod period(int index, LocalDateTime start, LocalDateTime end, long refund) {
        return SubscriptionPeriod.builder()
                .subscriptionPeriodId(UUID.randomUUID()).subscriptionId(SUBSCRIPTION_ID).userId(USER_ID)
                .periodIndex(index).periodStartAt(start).periodEndAt(end)
                .status(SubscriptionPeriodStatus.SCHEDULED).creditAmount(7_000L)
                .refundAmountKrw(refund).build();
    }
}
