package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.dto.account.WithdrawalBlockerResponse;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanupStatus;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.account.AccountIdentityTombstoneRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.billing.PaymentTransactionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.plan.PlanAccessService;
import jakarta.persistence.EntityManager;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import java.time.Instant;

@Service
@RequiredArgsConstructor
public class AccountWithdrawalService {
    private static final String ACTIVE_SUBSCRIPTION = "ACTIVE_SUBSCRIPTION";
    private static final String REFUND_IN_PROGRESS = "REFUND_IN_PROGRESS";
    private static final String PAYMENT_IN_PROGRESS = "PAYMENT_IN_PROGRESS";
    private static final String PROJECT_IN_PROGRESS = "PROJECT_IN_PROGRESS";
    private static final String PLAN_OPERATION_IN_PROGRESS = "PLAN_OPERATION_IN_PROGRESS";

    private final UserRepository userRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;
    private final PlanAccessService planAccessService;
    private final AccountLifecycleFence lifecycleFence;
    private final AccountIdentityHasher identityHasher;
    private final AccountIdentityTombstoneRepository tombstoneRepository;
    private final AccountWithdrawalCleanupRepository cleanupRepository;
    private final RefreshSessionService refreshSessionService;

    private final EntityManager entityManager;

    private com.java.bukae.security.authstate.AuthStateCoordinator authState;

    @org.springframework.beans.factory.annotation.Value("${app.auth-state.enabled:false}")
    private boolean authStateEnabled;

    @jakarta.annotation.PostConstruct
    void requireEnabledCoordinator() {
        if (authStateEnabled && authState == null) throw new IllegalStateException("Auth state coordinator is required");
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    void configureAuthState(com.java.bukae.security.authstate.AuthStateCoordinator coordinator) {
        this.authState = coordinator;
    }

    @Transactional(readOnly = true)
    public WithdrawalCheckResponse check(UUID userId) {
        requireUserId(userId);
        return evaluateBlockers(userId);
    }

    @Transactional
    public WithdrawalCheckResponse withdraw(UUID userId) {
        requireUserId(userId);
        lifecycleFence.lock(userId);
        var user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.USER_NOT_FOUND);
        }
        WithdrawalCheckResponse check = evaluateBlockers(userId);
        if (!check.allowed()) {
            return check;
        }

        // Redis must deny new access before any durable withdrawal mutation begins.
        if (authState != null) authState.preBlock(userId);
        projectWorkflowOutboxRepository.deadLetterPendingOrFailedByUserId(userId, "owner_withdrawn");

        String originalProvider = user.getProvider();
        String originalProviderId = user.getProviderId();
        String providerSubjectHash = identityHasher.hash(originalProvider, originalProviderId);
        Instant now = Instant.now();
        var existingTombstone = tombstoneRepository.findByProviderAndProviderSubjectHash(
                originalProvider, providerSubjectHash);
        if (existingTombstone.isPresent()) {
            AccountIdentityTombstone tombstone = existingTombstone.get();
            tombstone.reuseForWithdrawal(userId, now);
            tombstoneRepository.save(tombstone);
        } else {
            tombstoneRepository.save(AccountIdentityTombstone.builder()
                    .tombstoneId(UUID.randomUUID())
                    .provider(originalProvider)
                    .providerSubjectHash(providerSubjectHash)
                    .withdrawnUserId(userId)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }
        refreshSessionService.revokeAllForUser(userId);
        user.clearRolesForWithdrawal();
        user.withdraw(now);
        cleanupRepository.findByUserId(userId)
                .orElseGet(() -> cleanupRepository.save(AccountWithdrawalCleanup.builder()
                        .cleanupId(UUID.randomUUID())
                        .userId(userId)
                        .status(AccountWithdrawalCleanupStatus.PENDING)
                        .attempts(0)
                        .nextAttemptAt(now)
                        .createdAt(now)
                        .updatedAt(now)
                        .build()));
        entityManager.flush();
        return WithdrawalCheckResponse.allowedResponse();
    }

    private WithdrawalCheckResponse evaluateBlockers(UUID userId) {
        List<WithdrawalBlockerResponse> blockers = new java.util.ArrayList<>();
        if (subscriptionRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(SubscriptionStatus.ACTIVE, SubscriptionStatus.CANCEL_SCHEDULED))) {
            blockers.add(new WithdrawalBlockerResponse(ACTIVE_SUBSCRIPTION,
                    "이용 중인 구독을 먼저 정리해 주세요."));
        }
        if (subscriptionRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(SubscriptionStatus.REFUND_PENDING, SubscriptionStatus.REVIEW_REQUIRED))
                || paymentTransactionRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(PaymentTransactionStatus.REFUND_PENDING, PaymentTransactionStatus.REVIEW_REQUIRED))) {
            blockers.add(new WithdrawalBlockerResponse(REFUND_IN_PROGRESS,
                    "진행 중인 환불 처리가 끝난 뒤 탈퇴할 수 있습니다."));
        }
        if (paymentTransactionRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(PaymentTransactionStatus.CREATED))) {
            blockers.add(new WithdrawalBlockerResponse(PAYMENT_IN_PROGRESS,
                    "확정되지 않은 결제가 있어 탈퇴할 수 없습니다."));
        }
        if (projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)) {
            blockers.add(new WithdrawalBlockerResponse(PROJECT_IN_PROGRESS,
                    "프로젝트 작업을 정리하고 있습니다. 잠시 후 다시 시도해 주세요."));
        }
        if (planAccessService.hasInFlight(userId)) {
            blockers.add(new WithdrawalBlockerResponse(PLAN_OPERATION_IN_PROGRESS,
                    "진행 중인 분석 작업이 끝난 뒤 탈퇴할 수 있습니다."));
        }
        return blockers.isEmpty() ? WithdrawalCheckResponse.allowedResponse() : WithdrawalCheckResponse.blocked(blockers);
    }

    private void requireUserId(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
}
