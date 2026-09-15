package com.java.bukae.user.service.plan;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class PlanQueryServiceTest {
    @Test
    void disabledBillingKeepsBetaPurchaseDisabled() {
        UUID userId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        CurrentSubscriptionStateService states = mock(CurrentSubscriptionStateService.class);
        PlanAccessService access = mock(PlanAccessService.class);
        Clock clock = Clock.fixed(Instant.parse("2026-09-15T03:00:00Z"), ZoneOffset.UTC);
        PlanQueryService service = new PlanQueryService(
                users,
                subscriptions,
                states,
                new SubscriptionProductCatalog(),
                new BillingProperties(false, "disabled"),
                access,
                clock);
        given(users.existsById(userId)).willReturn(true);
        given(states.state(userId, java.time.LocalDateTime.parse("2026-09-15T12:00:00")))
                .willReturn(CurrentSubscriptionState.BETA);
        given(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(
                org.mockito.ArgumentMatchers.eq(userId), anySet())).willReturn(Optional.empty());
        given(access.trial(userId)).willReturn(new BetaTrial(2, 0, 0, 2));

        var response = service.get(userId);

        assertThat(response.purchaseEnabled()).isFalse();
        assertThat(response.planName()).isEqualTo("beta");
        assertThat(response.entitlements().referenceAnalysis()).isTrue();
        assertThat(response.catalog().policyVersion()).isEqualTo("unlimited-v1");
        assertThat(response.catalog().proMonthly().priceKrw()).isEqualTo(15_900L);
        assertThat(response.catalog().proSixMonth().priceKrw()).isEqualTo(59_400L);
    }
}
