package com.java.bukae.user.service.subscription;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.user.entity.subscription.*;
import com.java.bukae.user.repository.subscription.SubscriptionPeriodRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.CreditPolicyCatalogV1;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import java.time.*;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class LocalSubscriptionActivationServiceTest {

    @Test
    void monthlyActivation_shouldSnapshotOneScheduledPeriodWithoutGrant() {
        LocalDateTime activatedAt = LocalDateTime.of(2026, 7, 14, 10, 30);
        TestHarness harness = harness(activatedAt);

        SubscriptionActivationResult result = harness.service.activate(UUID.randomUUID(), ProductCode.PRO_MONTHLY);

        assertThat(result.subscription().getProductCode()).isEqualTo(ProductCode.PRO_MONTHLY);
        assertThat(result.subscription().getStatus()).isEqualTo(SubscriptionStatus.ACTIVE);
        assertThat(result.subscription().getTotalPriceKrw()).isEqualTo(15_900L);
        assertThat(result.subscription().getMonthlyCredits()).isEqualTo(7_000L);
        assertThat(result.subscription().getTermMonths()).isEqualTo(1);
        assertThat(result.subscription().getPeriodCount()).isEqualTo(1);
        assertThat(result.subscription().getServiceEndAt()).isEqualTo(activatedAt.plusMonths(1));
        assertThat(result.periods()).singleElement().satisfies(period -> {
            assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
            assertThat(period.getCreditAmount()).isEqualTo(7_000L);
            assertThat(period.getRefundAmountKrw()).isEqualTo(15_900L);
        });
    }

    @ParameterizedTest
    @CsvSource({
            "2024-01-29T10:00:00, 2024-02-29T10:00:00, 2024-03-29T10:00:00",
            "2024-01-30T10:00:00, 2024-02-29T10:00:00, 2024-03-30T10:00:00",
            "2024-01-31T10:00:00, 2024-02-29T10:00:00, 2024-03-31T10:00:00"
    })
    void sixMonthPeriods_shouldAnchorEachBoundaryToActivationAnniversary(
            LocalDateTime activatedAt, LocalDateTime firstEnd, LocalDateTime secondEnd) {
        TestHarness harness = harness(activatedAt);

        SubscriptionActivationResult result = harness.service.activate(UUID.randomUUID(), ProductCode.PRO_SIX_MONTH);

        assertThat(result.subscription().getTotalPriceKrw()).isEqualTo(59_400L);
        assertThat(result.subscription().getPeriodCount()).isEqualTo(6);
        assertThat(result.periods()).hasSize(6);
        assertThat(result.periods().get(0).getPeriodStartAt()).isEqualTo(activatedAt);
        assertThat(result.periods().get(0).getPeriodEndAt()).isEqualTo(firstEnd);
        assertThat(result.periods().get(1).getPeriodStartAt()).isEqualTo(firstEnd);
        assertThat(result.periods().get(1).getPeriodEndAt()).isEqualTo(secondEnd);
        assertThat(result.periods()).allSatisfy(period -> {
            assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.SCHEDULED);
            assertThat(period.getCreditAmount()).isEqualTo(7_000L);
            assertThat(period.getRefundAmountKrw()).isEqualTo(9_900L);
        });
    }

    @Test
    void activationService_shouldNotExistInProductionProfile() {
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.getEnvironment().setActiveProfiles("prod");
            context.register(LocalSubscriptionActivationService.class);
            context.refresh();
            assertThat(context.getBeansOfType(LocalSubscriptionActivationService.class)).isEmpty();
        }
    }

    @Test
    void subscriptionAndPeriod_shouldEnforceExplicitStateTransitions() {
        SubscriptionActivationResult result = harness(LocalDateTime.of(2026, 7, 14, 10, 0))
                .service.activate(UUID.randomUUID(), ProductCode.PRO_MONTHLY);
        Subscription subscription = result.subscription();
        SubscriptionPeriod period = result.periods().getFirst();

        subscription.scheduleCancellation();
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.CANCEL_SCHEDULED);
        subscription.end();
        assertThat(subscription.getStatus()).isEqualTo(SubscriptionStatus.ENDED);
        assertThatThrownBy(subscription::scheduleCancellation).isInstanceOf(IllegalStateException.class);

        period.markGranted();
        period.markUsed(LocalDateTime.of(2026, 7, 14, 10, 1));
        assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.USED);
        period.markRefunded();
        assertThat(period.getStatus()).isEqualTo(SubscriptionPeriodStatus.REFUNDED);
    }

    @Test
    void activation_shouldRejectSecondActiveSubscriptionBeforePersistence() {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        given(subscriptions.existsByUserIdAndStatusIn(any(UUID.class), anyCollection())).willReturn(true);
        Clock clock = Clock.fixed(Instant.parse("2026-07-14T01:00:00Z"), ApplicationClockConfig.SEOUL_ZONE);
        LocalSubscriptionActivationService service = new LocalSubscriptionActivationService(
                subscriptions, periods, new CreditPolicyCatalogV1(), clock);

        assertThatThrownBy(() -> service.activate(UUID.randomUUID(), ProductCode.PRO_MONTHLY))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class);
    }

    private TestHarness harness(LocalDateTime activatedAt) {
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        SubscriptionPeriodRepository periods = mock(SubscriptionPeriodRepository.class);
        given(subscriptions.existsByUserIdAndStatusIn(any(UUID.class), anyCollection())).willReturn(false);
        given(subscriptions.save(any(Subscription.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(periods.saveAll(anyList())).willAnswer(invocation -> invocation.getArgument(0));
        Instant instant = activatedAt.atZone(ApplicationClockConfig.SEOUL_ZONE).toInstant();
        Clock clock = Clock.fixed(instant, ApplicationClockConfig.SEOUL_ZONE);
        return new TestHarness(new LocalSubscriptionActivationService(
                subscriptions, periods, new CreditPolicyCatalogV1(), clock));
    }

    private record TestHarness(LocalSubscriptionActivationService service) { }
}
