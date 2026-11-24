package com.java.bukae.user.service.plan;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.dto.plan.ProGiftGrantRequest;
import com.java.bukae.user.entity.account.Role;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.billing.BillingCheckoutSessionRepository;
import com.java.bukae.user.repository.billing.BillingRenewalAttemptRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static com.java.bukae.config.ApplicationClockConfig.SEOUL_ZONE;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

class ProGiftGrantServiceTest {
    private static final Instant NOW = Instant.parse("2026-01-31T04:05:06Z");
    private static final LocalDateTime LOCAL_NOW = LocalDateTime.ofInstant(NOW, SEOUL_ZONE);
    private final UUID actorId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final ProGiftGrantRequest request = new ProGiftGrantRequest("user@example.test", UUID.randomUUID());
    private final UserRepository users = mock(UserRepository.class);
    private final AccountLifecycleFence fence = mock(AccountLifecycleFence.class);
    private final ProGiftGrantRepository grants = mock(ProGiftGrantRepository.class);
    private final SubscriptionRepository subscriptions = mock(SubscriptionRepository.class);
    private final BillingCheckoutSessionRepository checkouts = mock(BillingCheckoutSessionRepository.class);
    private final BillingRenewalAttemptRepository renewals = mock(BillingRenewalAttemptRepository.class);
    private final ProGiftGrantService service = new ProGiftGrantService(users, fence, grants, subscriptions, checkouts,
            mock(PaymentTransactionRepository.class), renewals, Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void bearerRoleDoesNotBypassCurrentAdminCheck() {
        given(users.existsWithStatusAndRole(actorId, UserStatus.ACTIVE, Role.ADMIN)).willReturn(false);
        assertRejected(ErrorCode.ACCESS_DENIED);

        verifyNoInteractions(fence, grants);
    }

    @Test
    void unexpiredCheckoutBlocksNewGrant() {
        givenRecipient();
        given(checkouts.existsByUserIdAndStatusInAndExpiresAtAfter(userId,
                Set.of(BillingCheckoutStatus.CREATED, BillingCheckoutStatus.AUTHENTICATED), LOCAL_NOW))
                .willReturn(true);

        assertRejected(ErrorCode.PRO_GIFT_BILLING_IN_PROGRESS);
    }

    @Test
    void duePaidTermBlocksGiftBeforeD0AttemptExists() {
        givenRecipient();
        givenPaidTerm(LOCAL_NOW);

        assertRejected(ErrorCode.PRO_GIFT_BILLING_IN_PROGRESS);
    }

    @Test
    void previousD0AttemptBlocksGiftEvenWhilePaidTermRemainsActive() {
        givenRecipient();
        UUID subscriptionId = givenPaidTerm(LOCAL_NOW.plusHours(1));
        given(renewals.existsBySourceSubscriptionIdAndAttemptNumber(subscriptionId, 0)).willReturn(true);

        assertRejected(ErrorCode.PRO_GIFT_BILLING_IN_PROGRESS);
    }

    private void givenRecipient() {
        given(users.existsWithStatusAndRole(actorId, UserStatus.ACTIVE, Role.ADMIN)).willReturn(true);
        given(users.findIdByEmail(request.email())).willReturn(Optional.of(userId));
        given(fence.requireActiveForAccountMutation(userId)).willReturn(User.builder().email(request.email()).build());
    }

    private UUID givenPaidTerm(LocalDateTime endsAt) {
        UUID subscriptionId = UUID.randomUUID();
        given(subscriptions.findLatestCancellableByUserIdForUpdate(userId)).willReturn(
                Optional.of(Subscription.builder().subscriptionId(subscriptionId).status(SubscriptionStatus.ACTIVE)
                        .serviceEndAt(endsAt).build()));
        return subscriptionId;
    }

    private void assertRejected(ErrorCode errorCode) {
        assertThatThrownBy(() -> service.grant(actorId, request)).isInstanceOfSatisfying(BusinessException.class,
                failure -> assertThat(failure.getErrorCode()).isEqualTo(errorCode));
        verify(grants, never()).save(any());
    }
}
