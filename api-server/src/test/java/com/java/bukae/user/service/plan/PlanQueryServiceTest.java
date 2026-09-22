package com.java.bukae.user.service.plan;

import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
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
        given(users.findById(userId)).willReturn(Optional.of(User.builder().id(userId).build()));
        given(states.state(userId, java.time.LocalDateTime.parse("2026-09-15T12:00:00")))
                .willReturn(CurrentSubscriptionState.BETA);
        given(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(
                org.mockito.ArgumentMatchers.eq(userId), anySet())).willReturn(Optional.empty());
        given(access.trial(userId)).willReturn(new BetaTrial(2, 0, 0, 2));

        var response = service.get(userId);

        assertThat(response.purchaseEnabled()).isFalse();
        assertThat(response.planName()).isEqualTo("beta");
        assertThat(response.entitlements().referenceAnalysis()).isTrue();
        assertThat(response.entitlements().adminAccess()).isFalse();
        assertThat(response.catalog().policyVersion()).isEqualTo("unlimited-v1");
        assertThat(response.catalog().proMonthly().priceKrw()).isEqualTo(15_900L);
        assertThat(response.catalog().proSixMonth().priceKrw()).isEqualTo(59_400L);
    }

    @ParameterizedTest
    @EnumSource(CurrentSubscriptionState.class)
    void adminCanUseAllFeaturesAndOpenCheckoutWithoutChangingMembership(CurrentSubscriptionState state) {
        var response = query(User.builder().roles(Set.of(Role.ADMIN)).build(), state,
                new BillingProperties(false, "toss"));

        assertThat(response.membershipState()).isEqualTo(state);
        assertThat(response.currentSubscription()).isNull();
        assertThat(response.purchaseEnabled()).isTrue();
        assertThat(response.entitlements().adminAccess()).isTrue();
        assertThat(response.entitlements().referenceAnalysis()).isTrue();
        assertThat(response.entitlements().proFeatures()).isTrue();
        assertThat(response.betaTrial().available()).isZero();
    }

    @Test
    void adminCannotOpenCheckoutWithoutConfiguredTossAdapter() {
        var response = query(User.builder().roles(Set.of(Role.ADMIN)).build(), CurrentSubscriptionState.BETA,
                new BillingProperties(false, "disabled"));

        assertThat(response.entitlements().adminAccess()).isTrue();
        assertThat(response.purchaseEnabled()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(value = UserStatus.class, names = {"BANNED", "WITHDRAWN"})
    void inactiveAdminDoesNotReceiveAdminEntitlements(UserStatus status) {
        var response = query(User.builder().status(status).roles(Set.of(Role.ADMIN)).build(),
                CurrentSubscriptionState.BETA, new BillingProperties(false, "toss"));

        assertThat(response.entitlements().adminAccess()).isFalse();
        assertThat(response.entitlements().referenceAnalysis()).isFalse();
        assertThat(response.entitlements().proFeatures()).isFalse();
        assertThat(response.purchaseEnabled()).isFalse();
    }

    @ParameterizedTest
    @EnumSource(CurrentSubscriptionState.class)
    void ordinaryUserKeepsExistingPlanRestrictions(CurrentSubscriptionState state) {
        var response = query(User.builder().roles(Set.of(Role.USER)).build(), state,
                new BillingProperties(true, "toss"));

        assertThat(response.entitlements().adminAccess()).isFalse();
        assertThat(response.entitlements().proFeatures()).isEqualTo(state == CurrentSubscriptionState.PRO);
        assertThat(response.entitlements().referenceAnalysis()).isEqualTo(state == CurrentSubscriptionState.PRO);
        assertThat(response.purchaseEnabled()).isEqualTo(state == CurrentSubscriptionState.BETA);
    }

    private com.java.bukae.user.dto.plan.UserPlanResponse query(
            User user, CurrentSubscriptionState state, BillingProperties billing) {
        UUID userId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        CurrentSubscriptionStateService states = mock(CurrentSubscriptionStateService.class);
        PlanAccessService access = mock(PlanAccessService.class);
        given(users.findById(userId)).willReturn(Optional.of(user));
        given(states.state(org.mockito.ArgumentMatchers.eq(userId), org.mockito.ArgumentMatchers.any()))
                .willReturn(state);
        given(access.trial(userId)).willReturn(new BetaTrial(2, 2, 0, 0));
        return new PlanQueryService(users, mock(SubscriptionRepository.class), states,
                new SubscriptionProductCatalog(), billing, access,
                Clock.fixed(Instant.parse("2026-09-15T03:00:00Z"), ZoneOffset.UTC)).get(userId);
    }
}
