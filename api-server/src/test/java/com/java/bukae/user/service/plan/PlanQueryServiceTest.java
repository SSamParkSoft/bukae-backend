package com.java.bukae.user.service.plan;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.config.BillingProperties;
import com.java.bukae.user.controller.PlanController;
import com.java.bukae.user.dto.plan.BetaTrial;
import com.java.bukae.user.dto.plan.UserPlanResponse;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.plan.ProGiftGrant;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.billing.SubscriptionProductCatalog;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.CurrentSubscriptionStateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.method.annotation.AuthenticationPrincipalArgumentResolver;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class PlanQueryServiceTest {
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-09-15T03:00:00Z"), ZoneOffset.UTC);
    private static final LocalDateTime NOW = LocalDateTime.parse("2026-09-15T12:00:00");

    @Test
    void disabledBillingKeepsBetaPurchaseDisabled() {
        UUID userId = UUID.randomUUID();
        UserRepository users = mock(UserRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        CurrentSubscriptionStateService states = mock(CurrentSubscriptionStateService.class);
        PlanAccessService access = mock(PlanAccessService.class);
        PlanQueryService service = new PlanQueryService(
                users,
                subscriptions,
                mock(ProGiftGrantRepository.class),
                states,
                new SubscriptionProductCatalog(),
                new BillingProperties(false, "disabled"),
                access,
                CLOCK);
        given(users.findById(userId)).willReturn(Optional.of(User.builder().id(userId).build()));
        given(states.state(userId, NOW)).willReturn(CurrentSubscriptionState.BETA);
        given(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(
                eq(userId), anySet())).willReturn(Optional.empty());
        given(access.trial(userId)).willReturn(new BetaTrial(2, 0, 0, 2));

        var response = service.get(userId, false);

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

    @Test
    void activeGiftReportsProWithoutAPaidSubscription() {
        ProGiftGrant gift = giftStartingAt(NOW);
        var response = query(User.builder().build(), CurrentSubscriptionState.BETA,
                new BillingProperties(true, "toss"), gift, gift);

        assertThat(response.planName()).isEqualTo("pro");
        assertThat(response.membershipState()).isEqualTo(CurrentSubscriptionState.PRO);
        assertThat(response.gift()).isEqualTo(new UserPlanResponse.Gift(NOW, NOW.plusMonths(1)));
        assertThat(response.currentSubscription()).isNull();
        assertThat(response.purchaseEnabled()).isFalse();
        assertThat(response.entitlements()).isEqualTo(new UserPlanResponse.Entitlements(true, true, false));
    }

    @Test
    void legacyPlanJsonKeepsItsExactKeysDuringActiveGift() throws Exception {
        UUID userId = UUID.randomUUID();
        User user = User.builder().id(userId).email("gift@example.com").build();
        ProGiftGrant gift = giftStartingAt(NOW);
        var service = queryService(userId, user, CurrentSubscriptionState.BETA,
                new BillingProperties(true, "toss"), gift, gift, null);
        var mvc = MockMvcBuilders.standaloneSetup(new PlanController(service))
                .setCustomArgumentResolvers(new AuthenticationPrincipalArgumentResolver()).build();
        var principal = UserPrincipal.create(user, Map.of());
        var context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        try {
            var mapper = new ObjectMapper();
            String path = "/api/v1/user/plan";
            var legacy = mapper.readTree(mvc.perform(get(path)).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            var optOut = mapper.readTree(mvc.perform(get(path).param("includeGift", "false")).andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString());
            var optIn = (ObjectNode) mapper.readTree(mvc.perform(get(path).param("includeGift", "true"))
                    .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());

            assertThat(legacy.properties()).extracting(Map.Entry::getKey).containsExactlyInAnyOrder(
                    "planName", "membershipState", "purchaseEnabled", "currentSubscription", "catalog",
                    "betaTrial", "entitlements");
            assertThat(legacy.path("membershipState").asText()).isEqualTo("PRO");
            assertThat(legacy.path("entitlements").path("proFeatures").asBoolean()).isTrue();
            assertThat(legacy.path("purchaseEnabled").asBoolean()).isFalse();
            assertThat(optOut).isEqualTo(legacy);
            var giftMetadata = optIn.remove("gift");
            assertThat(giftMetadata).isNotNull();
            assertThat(giftMetadata.properties()).extracting(Map.Entry::getKey)
                    .containsExactlyInAnyOrder("startsAt", "endsAt");
            assertThat(optIn).isEqualTo(legacy);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }

    @Test
    void upcomingGiftDisablesCheckoutWithoutGrantingProEarly() {
        LocalDateTime startsAt = NOW.plusDays(1);
        ProGiftGrant gift = giftStartingAt(startsAt);
        var response = query(User.builder().build(), CurrentSubscriptionState.BETA,
                new BillingProperties(true, "toss"), gift, gift);

        assertThat(response.membershipState()).isEqualTo(CurrentSubscriptionState.BETA);
        assertThat(response.gift()).isEqualTo(new UserPlanResponse.Gift(startsAt, startsAt.plusMonths(1)));
        assertThat(response.purchaseEnabled()).isFalse();
        assertThat(response.entitlements().proFeatures()).isFalse();
    }

    @Test
    void contiguousGiftPeriodsDisplayTheirFullAccessWindow() {
        var response = query(User.builder().build(), CurrentSubscriptionState.BETA,
                new BillingProperties(true, "toss"), giftStartingAt(NOW), giftStartingAt(NOW.plusMonths(1)));

        assertThat(response.membershipState()).isEqualTo(CurrentSubscriptionState.PRO);
        assertThat(response.gift()).isEqualTo(new UserPlanResponse.Gift(NOW, NOW.plusMonths(2)));
    }

    @Test
    void recoveryPendingTakesPrecedenceOverActiveGift() {
        ProGiftGrant gift = giftStartingAt(NOW);
        var response = query(User.builder().build(), CurrentSubscriptionState.RECOVERY_PENDING,
                new BillingProperties(true, "toss"), gift, gift);

        assertThat(response.membershipState()).isEqualTo(CurrentSubscriptionState.RECOVERY_PENDING);
        assertThat(response.gift()).isNotNull();
        assertThat(response.entitlements()).isEqualTo(new UserPlanResponse.Entitlements(false, false, false));
    }

    @Test
    void checkoutStaysClosedBetweenGiftExpiryAndContractFinalization() {
        Subscription waiting = Subscription.builder().termMonths(1).status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(NOW.minusMonths(2)).serviceEndAt(NOW.minusMonths(1)).build();
        waiting.deferRenewalUntil(NOW);
        var result = query(User.builder().status(UserStatus.ACTIVE).build(), CurrentSubscriptionState.BETA,
                new BillingProperties(true, "toss"), null, null, waiting);
        assertThat(result.membershipState()).isEqualTo(CurrentSubscriptionState.BETA);
        assertThat(result.purchaseEnabled()).isFalse();
    }

    @Test
    void scheduledCancellationShowsGiftDeferredEnd() {
        LocalDateTime paidEnd = NOW.plusDays(1);
        ProGiftGrant gift = giftStartingAt(paidEnd);
        Subscription subscription = Subscription.builder().termMonths(1).status(SubscriptionStatus.CANCEL_SCHEDULED)
                .serviceStartAt(NOW.minusMonths(1)).serviceEndAt(paidEnd).build();
        subscription.deferRenewalUntil(gift.getEndsAt());

        var response = query(User.builder().build(), CurrentSubscriptionState.PRO,
                new BillingProperties(true, "toss"), gift, gift, subscription);

        assertThat(response.currentSubscription().serviceEndAt()).isEqualTo(gift.getEndsAt());
        assertThat(response.currentSubscription().cancellationEffectiveAt()).isEqualTo(gift.getEndsAt());
    }

    private UserPlanResponse query(
            User user, CurrentSubscriptionState state, BillingProperties billing) {
        return query(user, state, billing, null, null);
    }

    private UserPlanResponse query(User user, CurrentSubscriptionState state, BillingProperties billing,
                                   ProGiftGrant firstGift, ProGiftGrant lastGift) {
        return query(user, state, billing, firstGift, lastGift, null);
    }

    private UserPlanResponse query(User user, CurrentSubscriptionState state, BillingProperties billing,
                                   ProGiftGrant firstGift, ProGiftGrant lastGift, Subscription subscription) {
        UUID userId = UUID.randomUUID();
        return queryService(userId, user, state, billing, firstGift, lastGift, subscription).get(userId, true);
    }

    private PlanQueryService queryService(UUID userId, User user, CurrentSubscriptionState state,
                                          BillingProperties billing, ProGiftGrant firstGift,
                                          ProGiftGrant lastGift, Subscription subscription) {
        UserRepository users = mock(UserRepository.class);
        SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
        ProGiftGrantRepository gifts = mock(ProGiftGrantRepository.class);
        CurrentSubscriptionStateService states = mock(CurrentSubscriptionStateService.class);
        PlanAccessService access = mock(PlanAccessService.class);
        given(users.findById(userId)).willReturn(Optional.of(user));
        given(subscriptions.findTopByUserIdAndStatusInOrderByServiceEndAtDesc(eq(userId), anySet()))
                .willReturn(Optional.ofNullable(subscription));
        if (firstGift != null) given(firstGift.getUserId()).willReturn(userId);
        given(gifts.findEarliestUnexpired(userId, NOW)).willReturn(Optional.ofNullable(firstGift));
        given(gifts.findLatestUnexpired(userId, NOW)).willReturn(Optional.ofNullable(lastGift));
        given(states.state(userId, NOW)).willReturn(state);
        given(access.trial(userId)).willReturn(new BetaTrial(2, 2, 0, 0));
        return new PlanQueryService(users, subscriptions, gifts, states,
                new SubscriptionProductCatalog(), billing, access, CLOCK);
    }

    private ProGiftGrant giftStartingAt(LocalDateTime startsAt) {
        ProGiftGrant gift = mock(ProGiftGrant.class);
        given(gift.getStartsAt()).willReturn(startsAt);
        given(gift.getEndsAt()).willReturn(startsAt.plusMonths(1));
        return gift;
    }
}
