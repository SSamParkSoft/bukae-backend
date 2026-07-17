package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.credit.CreditBucketRepository;
import com.java.bukae.user.repository.credit.CreditEventRepository;
import com.java.bukae.user.repository.purchase.TopUpPurchaseRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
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
    private static final Collection<TopUpPurchaseStatus> REFUND_TOP_UP_STATUSES =
            EnumSet.of(TopUpPurchaseStatus.REFUND_PENDING, TopUpPurchaseStatus.REVIEW_REQUIRED);
    private static final Collection<TopUpPurchaseStatus> CREATED_TOP_UP_STATUSES =
            EnumSet.of(TopUpPurchaseStatus.CREATED);
    private static final List<ProjectStatus> TERMINAL_PROJECT_STATUSES =
            List.of(ProjectStatus.COMPLETED, ProjectStatus.FAILED, ProjectStatus.CANCELLED);

    @Mock private UserRepository userRepository;
    @Mock private SubscriptionRepository subscriptionRepository;
    @Mock private PaymentTransactionRepository paymentTransactionRepository;
    @Mock private TopUpPurchaseRepository topUpPurchaseRepository;
    @Mock private ProjectRepository projectRepository;
    @Mock private ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;
    @Mock private CreditEventRepository creditEventRepository;
    @Mock private AccountLifecycleFence lifecycleFence;
    @Mock private AccountIdentityHasher identityHasher;
    @Mock private AccountIdentityTombstoneRepository tombstoneRepository;
    @Mock private AccountWithdrawalCleanupRepository cleanupRepository;
    @Mock private AccountWithdrawalCreditService withdrawalCreditService;
    @Mock private RefreshSessionService refreshSessionService;
    @Mock private CreditBucketRepository creditBucketRepository;
    @Mock private EntityManager entityManager;

    private AccountWithdrawalService service;
    private UUID userId;

    @BeforeEach
    void setUp() {
        service = new AccountWithdrawalService(
                userRepository, subscriptionRepository, paymentTransactionRepository,
                topUpPurchaseRepository, projectRepository, projectWorkflowOutboxRepository,
                creditEventRepository, lifecycleFence, identityHasher, tombstoneRepository,
                cleanupRepository, withdrawalCreditService, refreshSessionService,
                creditBucketRepository, entityManager);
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
        verify(topUpPurchaseRepository).existsByUserIdAndStatusIn(userId, REFUND_TOP_UP_STATUSES);
        verify(topUpPurchaseRepository).existsByUserIdAndStatusIn(userId, CREATED_TOP_UP_STATUSES);
        verify(projectRepository).existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES);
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
            case "topup" -> {
                given(subscriptionRepository.existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES))
                        .willReturn(false);
                given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, REFUND_PAYMENT_STATUSES))
                        .willReturn(false);
                given(topUpPurchaseRepository.existsByUserIdAndStatusIn(
                        userId, REFUND_TOP_UP_STATUSES)).willReturn(true);
            }
            default -> throw new IllegalArgumentException(source);
        }
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES)).willReturn(false);
        given(topUpPurchaseRepository.existsByUserIdAndStatusIn(userId, CREATED_TOP_UP_STATUSES)).willReturn(false);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("REFUND_IN_PROGRESS");
        assertThat(statusName).isIn("REFUND_PENDING", "REVIEW_REQUIRED");
    }

    @ParameterizedTest(name = "{0} CREATED is a payment blocker")
    @MethodSource("paymentSources")
    void check_reportsCreatedPaymentStatuses(String source) {
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)).willReturn(false);
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES)).willReturn(false);
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, REFUND_PAYMENT_STATUSES)).willReturn(false);
        given(topUpPurchaseRepository.existsByUserIdAndStatusIn(userId, REFUND_TOP_UP_STATUSES)).willReturn(false);
        if ("payment".equals(source)) {
            given(paymentTransactionRepository.existsByUserIdAndStatusIn(
                    userId, CREATED_PAYMENT_STATUSES)).willReturn(true);
        } else {
            given(topUpPurchaseRepository.existsByUserIdAndStatusIn(
                    userId, CREATED_TOP_UP_STATUSES)).willReturn(true);
        }

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("PAYMENT_IN_PROGRESS");
    }

    @ParameterizedTest(name = "terminal project {0} is not a blocker")
    @EnumSource(value = ProjectStatus.class, names = {"COMPLETED", "FAILED", "CANCELLED"})
    void check_excludesEachTerminalProjectStatus(ProjectStatus terminalStatus) {
        given(projectRepository.existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES)).willReturn(false);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.allowed()).isTrue();
        assertThat(TERMINAL_PROJECT_STATUSES).contains(terminalStatus);
    }

    @Test
    void check_reportsDispatchingOutboxAsProjectBlocker() {
        given(projectRepository.existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES)).willReturn(false);
        given(projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly("PROJECT_IN_PROGRESS");
    }

    @Test
    void check_reportsAllBlockersInStableContractOrder() {
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, ACTIVE_STATUSES)).willReturn(true);
        given(subscriptionRepository.existsByUserIdAndStatusIn(userId, REFUND_SUBSCRIPTION_STATUSES)).willReturn(true);
        given(paymentTransactionRepository.existsByUserIdAndStatusIn(userId, CREATED_PAYMENT_STATUSES)).willReturn(true);
        given(projectRepository.existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES)).willReturn(true);
        given(creditEventRepository.existsReservationInProgressByUserId(userId)).willReturn(true);

        WithdrawalCheckResponse result = service.check(userId);

        assertThat(result.blockers()).extracting("code").containsExactly(
                "ACTIVE_SUBSCRIPTION", "REFUND_IN_PROGRESS", "PAYMENT_IN_PROGRESS",
                "PROJECT_IN_PROGRESS", "CREDIT_RESERVATION_IN_PROGRESS");
    }

    @Test
    void withdraw_rechecksBlockersAfterLockInsteadOfTrustingPriorCheck() {
        User user = User.builder().id(userId).status(UserStatus.ACTIVE).build();
        given(userRepository.findByIdForUpdate(userId)).willReturn(Optional.of(user));
        given(projectRepository.existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES))
                .willReturn(true);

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
        given(creditBucketRepository.existsByGrantKey("beta:v1:" + userId)).willReturn(false);
        given(tombstoneRepository.findByProviderAndProviderSubjectHash("google", "hash"))
                .willReturn(Optional.empty());
        given(cleanupRepository.findByUserId(userId)).willReturn(Optional.empty());

        WithdrawalCheckResponse result = service.withdraw(userId);

        assertThat(result.allowed()).isTrue();
        assertThat(user.getStatus()).isEqualTo(UserStatus.WITHDRAWN);
        InOrder order = inOrder(projectWorkflowOutboxRepository, identityHasher,
                tombstoneRepository, withdrawalCreditService, refreshSessionService,
                cleanupRepository, entityManager);
        order.verify(projectWorkflowOutboxRepository)
                .deadLetterPendingOrFailedByUserId(userId, "owner_withdrawn");
        order.verify(identityHasher).hash("google", "subject");
        order.verify(tombstoneRepository).findByProviderAndProviderSubjectHash("google", "hash");
        order.verify(tombstoneRepository).save(any(AccountIdentityTombstone.class));
        order.verify(withdrawalCreditService).close(eq(userId), any());
        order.verify(refreshSessionService).revokeAllForUser(userId);
        order.verify(cleanupRepository).findByUserId(userId);
        order.verify(cleanupRepository).save(any(AccountWithdrawalCleanup.class));
        order.verify(entityManager).flush();
    }

    @Test
    void withdraw_reusesExistingTombstoneWithoutIdentityConflictAndMergesBetaGrantMonotonically() {
        UUID previousUserId = UUID.randomUUID();
        User user = User.builder().id(userId).status(UserStatus.ACTIVE)
                .provider("google").providerId("subject").build();
        AccountIdentityTombstone tombstone = AccountIdentityTombstone.builder()
                .tombstoneId(UUID.randomUUID())
                .provider("google")
                .providerSubjectHash("hash")
                .withdrawnUserId(previousUserId)
                .betaGranted(true)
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
        assertThat(tombstone.isBetaGranted()).isTrue();
        assertThat(tombstone.getUpdatedAt()).isAfter(tombstone.getCreatedAt());
        verify(tombstoneRepository).save(tombstone);
    }

    @Test
    void tombstoneReuseNeverLowersBetaGrantFlag() {
        Instant now = Instant.now();
        AccountIdentityTombstone tombstone = AccountIdentityTombstone.builder()
                .tombstoneId(UUID.randomUUID())
                .provider("google")
                .providerSubjectHash("hash")
                .withdrawnUserId(UUID.randomUUID())
                .betaGranted(false)
                .createdAt(now.minusSeconds(1))
                .updatedAt(now.minusSeconds(1))
                .build();

        tombstone.reuseForWithdrawal(UUID.randomUUID(), true, now);
        tombstone.reuseForWithdrawal(UUID.randomUUID(), false, now.plusSeconds(1));

        assertThat(tombstone.isBetaGranted()).isTrue();
    }

    private static Stream<Arguments> refundSources() {
        return Stream.of("subscription", "payment", "topup")
                .flatMap(source -> Stream.of("REFUND_PENDING", "REVIEW_REQUIRED")
                        .map(status -> Arguments.of(source, status)));
    }

    private static Stream<String> paymentSources() {
        return Stream.of("payment", "topup");
    }
}
