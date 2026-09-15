package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.plan.PlanAccessService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Collection;
import java.util.EnumSet;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AccountWithdrawalServiceTest {
    private static final Collection<SubscriptionStatus> ACTIVE_STATUSES =
            EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED);
    private static final Collection<SubscriptionStatus> REFUND_SUBSCRIPTION_STATUSES =
            EnumSet.of(SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED);
    private static final Collection<PaymentTransactionStatus> REFUND_PAYMENT_STATUSES =
            EnumSet.of(PaymentTransactionStatus.REFUND_PENDING, PaymentTransactionStatus.REVIEW_REQUIRED);
    private static final Collection<PaymentTransactionStatus> CREATED_PAYMENT_STATUSES =
            EnumSet.of(PaymentTransactionStatus.CREATED);
    @Mock private UserRepository userRepository;
    @Mock private SubscriptionRepository subscriptionRepository;
    @Mock private PaymentTransactionRepository paymentTransactionRepository;
    @Mock private ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;
    @Mock private AccountLifecycleFence lifecycleFence;
    @Mock private AccountIdentityHasher identityHasher;
    @Mock private AccountIdentityTombstoneRepository tombstoneRepository;
    @Mock private AccountWithdrawalCleanupRepository cleanupRepository;
    @Mock private RefreshSessionService refreshSessionService;
    @Mock private PlanAccessService planAccessService;
    @Mock private EntityManager entityManager;

    private AccountWithdrawalService service;
    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new AccountWithdrawalService(
                userRepository, subscriptionRepository, paymentTransactionRepository,
                projectWorkflowOutboxRepository, planAccessService, lifecycleFence, identityHasher,
                tombstoneRepository, cleanupRepository, refreshSessionService, entityManager);
        userId = UUID.randomUUID();
    }

    @Test
    void check_whenNoBlockers_isAllowed() {
        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.allowed()).isTrue();
        assertThat(result.code()).isEqualTo("ACCOUNT_WITHDRAWAL_ALLOWED");
        assertThat(result.blockers()).isEmpty();
        verify(subscriptionRepository).existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES);
        verify(subscriptionRepository).existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES);
        verify(paymentTransactionRepository).existsByUserIdAndStatusIn(userId, REFUND_PAYMENT_STATUSES);
        verify(paymentTransactionRepository).existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES);
    }

    @ParameterizedTest(name = "subscription {0} is an active blocker")
    @EnumSource(value = SubscriptionStatus.class, names = {"ACTIVE", "CANCEL_SCHEDULED"})
    void check_reportsActiveSubscriptionStatuses(SubscriptionStatus status) {
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("ACTIVE_SUBSCRIPTION");
        assertThat(ACTIVE_STATUSES).contains(status);
    }

    @ParameterizedTest(name = "{0} {1} is a refund blocker")
    @MethodSource("refundSources")
    void check_reportsRefundStatusesAcrossAllSources(String source, String statusName) {
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)).willReturn(false);
        switch (source) {
            case "subscription" -> given(subscriptionRepository.existsByUserIdAndStatusIn(
                    userId, REFUND_SUBSCRIPTION_STATUSES)).willReturn(true);
            case "payment" -> {
                given(subscriptionRepository.existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES))
                        .willReturn(false);
                given(paymentTransactionRepository.existsByUserIdAndStatusIn(
                        userId, REFUND_PAYMENT_STATUSES)).willReturn(true);
            }
            default -> throw new IllegalArgumentException(source);
        }
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES)).willReturn(false);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("REFUND_IN_PROGRESS");
        assertThat(statusName).isIn("REFUND_PENDING", "REVIEW_REQUIRED");
    }

    @Test
    void check_reportsCreatedPayment() {
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, REFUND_PAYMENT_STATUSES))
                .willReturn(false);
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES))
                .willReturn(true);
        assertThat(service.check(userId).blockers()).extracting("code")
                .containsExactly("PAYMENT_IN_PROGRESS");
    }

    @Test
    void withdraw_blocksInFlightTrialUnderAccountFence() {
        User user = User.builder().id(userId).status(UserStatus.ACTIVE).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(planAccessService.hasInFlight(userId)).willReturn(true);

        assertThat(service.withdraw(userId).blockers()).extracting("code")
                .containsExactly("PLAN_OPERATION_IN_PROGRESS");
        InOrder order = inOrder(lifecycleFence, userRepository, planAccessService);
        order.verify(lifecycleFence).lock(userId);
        order.verify(userRepository).findByIdForUpdate(userId);
        order.verify(planAccessService).hasInFlight(userId);
        assertThat(user.getStatus()).isEqualTo(UserStatus.ACTIVE);
        verify(refreshSessionService, never()).revokeAllForUser(userId);
    }

    @Test
    void check_reportsDispatchingOutboxAsTransientProjectBlocker() {
        given(projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).singleElement().satisfies(blocker -> {
            assertThat(blocker.code()).isEqualTo("PROJECT_IN_PROGRESS");
            assertThat(blocker.message()).isEqualTo(
                    "프로젝트 작업을 정리하고 있습니다. 잠시 후 다시 시도해 주세요.");
        });
    }

    @Test
    void check_reportsAllBlockersInStableContractOrder() {
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)).willReturn(true);
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES)).willReturn(true);
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES)).willReturn(true);
        given(projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)).willReturn(true);
        given(planAccessService.hasInFlight(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly(
                "ACTIVE_SUBSCRIPTION", "REFUND_IN_PROGRESS", "PAYMENT_IN_PROGRESS",
                "PROJECT_IN_PROGRESS", "PLAN_OPERATION_IN_PROGRESS");
    }

    @Test
    void withdraw_rechecksBlockersAfterLockInsteadOfTrustingPriorCheck() {
        User user = User.builder().id(userId).status(UserStatus.ACTIVE).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.withdraw(userId);

        assertThat(result.allowed()).isFalse();
        assertThat(result.code()).isEqualTo("ACCOUNT_WITHDRAWAL_BLOCKED");
        verify(lifecycleFence).lock(userId);
        verify(userRepository).findByIdForUpdate(userId);
    }

    @Test
    void withdraw_whenUserIsNotActive_failsBeforeBlockerQueries() {
        User user = User.builder().id(userId).status(UserStatus.WITHDRAWN).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));

        assertThatThrownBy(() -> service.withdraw(userId)).isInstanceOf(BusinessException.class);
        verify(subscriptionRepository, never()).existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES);
    }

    @Test
    void withdraw_whenAllowed_runsLockedMutationOrderAndFlushes() {
        User user = User.builder().id(userId).status(UserStatus.ACTIVE)
                .provider("google").providerId("subject").build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(identityHasher.hash("google", "subject")).willReturn("hash");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hash"))
                .willReturn(Optional.empty());
        given(cleanupRepository.findByUserId(userId)).willReturn(Optional.empty());

        WithdrawalCheckResponse result = service.withdraw(userId);

        assertThat(result.allowed()).isTrue();
        assertThat(user.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        InOrder order = inOrder(projectWorkflowOutboxRepository, identityHasher,
                tombstoneRepository, refreshSessionService,
                cleanupRepository, entityManager);
        order.verify(projectWorkflowOutboxRepository)
                .deadLetterPendingOrFailedByUserId(userId, "owner_withdrawn");
        order.verify(identityHasher).hash("google", "subject");
        order.verify(tombstoneRepository).findByProviderAndProviderSubjectHash("google", "hash");
        order.verify(tombstoneRepository).save(any(AccountIdentityTombstone.class));
        order.verify(refreshSessionService).revokeAllForUser(userId);
        order.verify(cleanupRepository).findByUserId(userId);
        order.verify(cleanupRepository).save(any(AccountWithdrawalCleanup.class));
        order.verify(entityManager).flush();
    }

    @Test
    void withdraw_reusesExistingTombstoneWithoutIdentityConflict() {
        UUID previousUserId = UUID.randomUUID();
        User user = User.builder().id(userId).status(UserStatus.ACTIVE)
                .provider("google").providerId("subject").build();
        AccountIdentityTombstone tombstone = AccountIdentityTombstone.builder()
                .tombstoneId(UUID.randomUUID())
                .provider("google")
                .providerSubjectHash("hash")
                .withdrawnUserId(previousUserId)
                .createdAt(Instant.now().minusSeconds(10))
                .updatedAt(Instant.now().minusSeconds(10))
                .build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(identityHasher.hash("google", "subject")).willReturn("hash");
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hash"))
                .willReturn(Optional.of(tombstone));
        given(cleanupRepository.findByUserId(userId)).willReturn(Optional.empty());

        assertThat(service.withdraw(userId).allowed()).isTrue();

        assertThat(tombstone.getWithdrawnUserId()).isEqualTo(userId);
        assertThat(tombstone.getUpdatedAt()).isAfter(tombstone.getCreatedAt());
        verify(tombstoneRepository).save(tombstone);
    }

    private static Stream<Arguments> refundSources() {
        return Stream.of("subscription", "payment")
                .flatMap(source -> Stream.of("REFUND_PENDING", "REVIEW_REQUIRED")
                        .map(status -> Arguments.of(source, status)));
    }

}
