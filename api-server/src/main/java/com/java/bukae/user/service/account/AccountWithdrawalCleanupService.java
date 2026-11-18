package com.java.bukae.user.service.account;

import com.java.bukae.feedback.FeedbackWriter;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.service.ProjectStorageAssetService;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import com.java.bukae.user.entity.account.AccountWithdrawalCleanupStatus;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.account.AccountWithdrawalCleanupRepository;
import com.java.bukae.user.repository.account.AccountWithdrawalProjectDataRepository;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class AccountWithdrawalCleanupService {

    private static final Duration STALE_LEASE = Duration.ofMinutes(10);
    private static final long MAX_RETRY_DELAY_SECONDS = 3600L;
    private static final int MAX_ATTEMPTS = 10;

    private final AccountWithdrawalCleanupRepository cleanupRepository;
    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final ProjectStorageAssetService storageAssetService;
    private final AccountWithdrawalProjectDataRepository projectDataRepository;
    private final FeedbackWriter feedbackWriter;
    private final AccountWithdrawalFeatureGate featureGate;
    private final TransactionTemplate transactionTemplate;

    public AccountWithdrawalCleanupService(
            AccountWithdrawalCleanupRepository cleanupRepository,
            UserRepository userRepository,
            ProjectRepository projectRepository,
            ProjectStorageAssetService storageAssetService,
            AccountWithdrawalProjectDataRepository projectDataRepository,
            FeedbackWriter feedbackWriter,
            AccountWithdrawalFeatureGate featureGate,
            PlatformTransactionManager transactionManager
    ) {
        this.cleanupRepository = cleanupRepository;
        this.userRepository = userRepository;
        this.projectRepository = projectRepository;
        this.storageAssetService = storageAssetService;
        this.projectDataRepository = projectDataRepository;
        this.feedbackWriter = feedbackWriter;
        this.featureGate = featureGate;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    /** Processes one due row. Scheduler callers must still apply the feature gate before invoking. */
    public boolean processOne(UUID userId) {
        if (!featureGate.allows(userId)) {
            return false;
        }
        CleanupClaim claim = claim(userId);
        if (claim == null) {
            return false;
        }
        try {
            for (UUID projectId : claim.projectIds()) {
                storageAssetService.deleteCanonicalProjectAssets(claim.userId(), projectId);
            }
            if (finalizeClaim(claim)) {
                return true;
            }
            return false;
        } catch (RuntimeException exception) {
            markFailure(claim, exception);
            log.warn("account withdrawal cleanup failed: cleanup_id={} user_id={} type={}",
                    claim.cleanupId(), claim.userId(), exception.getClass().getSimpleName());
            return false;
        }
    }

    public int processDueBatch() {
        if (!featureGate.isEnabled()) {
            return 0;
        }
        Instant now = Instant.now();
        List<UUID> userIds = cleanupRepository.findDueUserIds(now, now.minus(STALE_LEASE));
        int completed = 0;
        for (UUID userId : userIds) {
            if (!featureGate.allows(userId)) {
                continue;
            }
            try {
                if (processOne(userId)) {
                    completed += 1;
                }
            } catch (RuntimeException exception) {
                log.warn("account withdrawal cleanup item failed: user_id={} type={}",
                        userId, exception.getClass().getSimpleName());
            }
        }
        return completed;
    }

    private CleanupClaim claim(UUID userId) {
        return transactionTemplate.execute(status -> {
            Instant now = Instant.now();
            Optional<AccountWithdrawalCleanup> candidate = cleanupRepository.findDueForUserForUpdateSkipLocked(
                    userId, now, now.minus(STALE_LEASE));
            if (candidate.isEmpty()) {
                return null;
            }
            if (!userRepository.findByIdForUpdate(userId)
                    .map(user -> user.getStatus() == UserStatus.WITHDRAWN)
                    .orElse(false)) {
                return null;
            }
            AccountWithdrawalCleanup cleanup = candidate.get();
            UUID claimToken = UUID.randomUUID();
            List<UUID> projectIds = List.copyOf(projectRepository.findIdsByUserId(userId));
            cleanup.claim(claimToken, now);
            cleanupRepository.saveAndFlush(cleanup);
            return new CleanupClaim(cleanup.getCleanupId(), userId, claimToken, projectIds);
        });
    }

    private boolean finalizeClaim(CleanupClaim claim) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            AccountWithdrawalCleanup cleanup = cleanupRepository.findByIdForUpdate(claim.cleanupId())
                    .orElse(null);
            if (!ownsClaim(cleanup, claim)) {
                return false;
            }
            projectDataRepository.anonymizeRetainedTelemetry(claim.userId(), claim.projectIds());
            projectDataRepository.deleteProjectData(claim.userId(), claim.projectIds());
            feedbackWriter.deleteForWithdrawnUser(claim.userId());
            cleanup.complete(Instant.now());
            cleanupRepository.save(cleanup);
            return true;
        }));
    }

    private void markFailure(CleanupClaim claim, RuntimeException exception) {
        transactionTemplate.executeWithoutResult(status -> {
            AccountWithdrawalCleanup cleanup = cleanupRepository.findByIdForUpdate(claim.cleanupId())
                    .orElse(null);
            if (!ownsClaim(cleanup, claim)) {
                return;
            }
            Instant now = Instant.now();
            String error = redactedError(exception);
            if (cleanup.getAttempts() >= MAX_ATTEMPTS) {
                cleanup.reviewRequired(now, error);
            } else {
                long delay = Math.min(MAX_RETRY_DELAY_SECONDS,
                        30L * (1L << Math.min(cleanup.getAttempts() - 1, 7)));
                cleanup.retry(now, now.plusSeconds(delay), error);
            }
            cleanupRepository.save(cleanup);
        });
    }

    private boolean ownsClaim(AccountWithdrawalCleanup cleanup, CleanupClaim claim) {
        return cleanup != null
                && cleanup.getStatus() == AccountWithdrawalCleanupStatus.PROCESSING
                && Objects.equals(cleanup.getClaimToken(), claim.claimToken());
    }

    private String redactedError(RuntimeException exception) {
        String type = exception.getClass().getSimpleName();
        return type.length() > 120 ? type.substring(0, 120) : type;
    }

    private record CleanupClaim(UUID cleanupId, UUID userId, UUID claimToken, List<UUID> projectIds) {
    }
}
