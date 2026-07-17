package com.java.bukae.user.service.account;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectWorkflowOutboxRepository;
import com.java.bukae.user.dto.account.WithdrawalBlockerResponse;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.credit.CreditEventStatus;
import com.java.bukae.user.entity.credit.CreditEventType;
import com.java.bukae.user.entity.purchase.TopUpPurchaseStatus;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanupStatus;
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
    private static final String CREDIT_RESERVATION_IN_PROGRESS = "CREDIT_RESERVATION_IN_PROGRESS";

    private static final List<ProjectStatus> TERMINAL_PROJECT_STATUSES = List.of(
            ProjectStatus.COMPLETED, ProjectStatus.FAILED, ProjectStatus.CANCELLED);

    private final UserRepository userRepository;
    private final SubscriptionRepository subscriptionRepository;
    private final PaymentTransactionRepository paymentTransactionRepository;
    private final TopUpPurchaseRepository topUpPurchaseRepository;
    private final ProjectRepository projectRepository;
    private final ProjectWorkflowOutboxRepository projectWorkflowOutboxRepository;
    private final CreditEventRepository creditEventRepository;
    private final AccountLifecycleFence lifecycleFence;
    private final AccountIdentityHasher identityHasher;
    private final AccountIdentityTombstoneRepository tombstoneRepository;
    private final AccountWithdrawalCleanupRepository cleanupRepository;
    private final AccountWithdrawalCreditService withdrawalCreditService;
    private final RefreshSessionService refreshSessionService;
    private final CreditBucketRepository creditBucketRepository;

    private final EntityManager entityManager;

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

        projectWorkflowOutboxRepository.deadLetterPendingOrFailedByUserId(userId, "owner_withdrawn");

        String originalProvider = user.getProvider();
        String originalProviderId = user.getProviderId();
        String providerSubjectHash = identityHasher.hash(originalProvider, originalProviderId);
        boolean betaGranted = creditBucketRepository.existsByGrantKey("beta:v1:" + userId);
        Instant now = Instant.now();
        var existingTombstone = tombstoneRepository.findByProviderAndProviderSubjectHash(
                originalProvider, providerSubjectHash);
        if (existingTombstone.isPresent()) {
            AccountIdentityTombstone tombstone = existingTombstone.get();
            if (!userId.equals(tombstone.getWithdrawnUserId()) || tombstone.isBetaGranted() != betaGranted) {
                throw new BusinessException(ErrorCode.SYSTEM_ERROR, "account identity tombstone conflict");
            }
        } else {
            tombstoneRepository.save(AccountIdentityTombstone.builder()
                    .tombstoneId(UUID.randomUUID())
                    .provider(originalProvider)
                    .providerSubjectHash(providerSubjectHash)
                    .withdrawnUserId(userId)
                    .betaGranted(betaGranted)
                    .createdAt(now)
                    .updatedAt(now)
                    .build());
        }
        withdrawalCreditService.close(userId, now);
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
                userId, EnumSet.of(PaymentTransactionStatus.REFUND_PENDING, PaymentTransactionStatus.REVIEW_REQUIRED))
                || topUpPurchaseRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(TopUpPurchaseStatus.REFUND_PENDING, TopUpPurchaseStatus.REVIEW_REQUIRED))) {
            blockers.add(new WithdrawalBlockerResponse(REFUND_IN_PROGRESS,
                    "진행 중인 환불 처리가 끝난 뒤 탈퇴할 수 있습니다."));
        }
        if (paymentTransactionRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(PaymentTransactionStatus.CREATED))
                || topUpPurchaseRepository.existsByUserIdAndStatusIn(
                userId, EnumSet.of(TopUpPurchaseStatus.CREATED))) {
            blockers.add(new WithdrawalBlockerResponse(PAYMENT_IN_PROGRESS,
                    "확정되지 않은 결제가 있어 탈퇴할 수 없습니다."));
        }
        if (projectRepository.existsByUserIdAndStatusNotIn(userId, TERMINAL_PROJECT_STATUSES)
                || projectWorkflowOutboxRepository.existsDispatchingByUserId(userId)) {
            blockers.add(new WithdrawalBlockerResponse(PROJECT_IN_PROGRESS,
                    "진행 중인 프로젝트가 있어 먼저 완료하거나 취소해 주세요."));
        }
        if (creditEventRepository.existsReservationInProgressByUserId(userId)) {
            blockers.add(new WithdrawalBlockerResponse(CREDIT_RESERVATION_IN_PROGRESS,
                    "진행 중인 크레딧 사용 작업이 끝난 뒤 탈퇴할 수 있습니다."));
        }
        return blockers.isEmpty() ? WithdrawalCheckResponse.allowedResponse() : WithdrawalCheckResponse.blocked(blockers);
    }

    private void requireUserId(UUID userId) {
        if (userId == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE);
        }
    }
}
