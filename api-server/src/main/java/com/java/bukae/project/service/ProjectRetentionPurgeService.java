package com.java.bukae.project.service;

import com.java.bukae.config.ApplicationClockConfig;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.repository.ProjectRetentionPurgeDataRepository;
import com.java.bukae.project.repository.ProjectRetentionPurgeRepository;
import io.micrometer.core.instrument.MeterRegistry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
public class ProjectRetentionPurgeService {

    private static final int MAX_ATTEMPTS = 10;
    private static final int DEFAULT_BATCH_SIZE = 20;
    private static final Duration STALE_LEASE = Duration.ofMinutes(10);
    private static final long BASE_RETRY_SECONDS = 30L;
    private static final long MAX_RETRY_SECONDS = 3600L;

    private final ProjectRetentionPurgeRepository purgeRepository;
    private final ProjectRetentionPurgeDataRepository purgeDataRepository;
    private final ProjectStorageAssetService storageAssetService;
    private final Clock applicationClock;
    private final MeterRegistry meterRegistry;
    private final TransactionTemplate transactionTemplate;
    private final boolean purgeEnabled;
    private final int batchSize;

    public ProjectRetentionPurgeService(
            ProjectRetentionPurgeRepository purgeRepository,
            ProjectRetentionPurgeDataRepository purgeDataRepository,
            ProjectStorageAssetService storageAssetService,
            PlatformTransactionManager transactionManager,
            Clock applicationClock,
            MeterRegistry meterRegistry,
            @Value("${app.project-retention.purge-enabled:false}") boolean purgeEnabled,
            @Value("${app.project-retention.purge-batch-size:20}") int batchSize
    ) {
        this.purgeRepository = purgeRepository;
        this.purgeDataRepository = purgeDataRepository;
        this.storageAssetService = storageAssetService;
        this.applicationClock = applicationClock;
        this.meterRegistry = meterRegistry;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.purgeEnabled = purgeEnabled;
        this.batchSize = Math.max(1, batchSize > 0 ? batchSize : DEFAULT_BATCH_SIZE);
    }

    public int processDueBatch() {
        if (!purgeEnabled) {
            return 0;
        }
        LocalDateTime now = now();
        List<PurgeClaim> claims = claimDue(now, batchSize);
        int completed = 0;
        for (PurgeClaim claim : claims) {
            if (processClaim(claim)) {
                completed++;
            }
        }
        return completed;
    }

    /** Explicit operator retry. It can reclaim a retry-limit row without restoring access. */
    public boolean purgeOne(UUID projectId) {
        Objects.requireNonNull(projectId, "projectId");
        LocalDateTime now = now();
        Optional<PurgeClaim> claim = claimOne(projectId, now);
        if (claim.isEmpty()) {
            return false;
        }
        if (claim.get().alreadyPurged()) {
            return true;
        }
        return processClaim(claim.get());
    }

    private List<PurgeClaim> claimDue(LocalDateTime now, int requestedBatchSize) {
        return transactionTemplate.execute(status -> purgeRepository
                .findDueForUpdateSkipLocked(now, now.minus(STALE_LEASE), requestedBatchSize)
                .stream()
                .map(project -> claim(project, now))
                .toList());
    }

    private Optional<PurgeClaim> claimOne(UUID projectId, LocalDateTime now) {
        return transactionTemplate.execute(status -> {
            Project project = purgeRepository.findByIdForUpdate(projectId).orElse(null);
            if (project == null) {
                return Optional.empty();
            }
            if (project.getRetentionStatus() == ProjectRetentionStatus.PURGED) {
                return Optional.of(new PurgeClaim(projectId, project.getUserId(), null, true));
            }
            if (!isManualClaimable(project, now)) {
                return Optional.empty();
            }
            return Optional.of(claim(project, now));
        });
    }

    private PurgeClaim claim(Project project, LocalDateTime now) {
        UUID token = UUID.randomUUID();
        project.claimRetentionPurge(token, now);
        purgeRepository.flush();
        return new PurgeClaim(project.getProjectId(), project.getUserId(), token, false);
    }

    private boolean processClaim(PurgeClaim claim) {
        try {
            storageAssetService.deleteCanonicalProjectAssets(claim.userId(), claim.projectId());
            return finalizeClaim(claim);
        } catch (RuntimeException exception) {
            markFailure(claim, exception);
            return false;
        }
    }

    private boolean finalizeClaim(PurgeClaim claim) {
        return Boolean.TRUE.equals(transactionTemplate.execute(status -> {
            Project project = purgeRepository.findByIdForUpdate(claim.projectId()).orElse(null);
            if (project == null || !project.ownsRetentionPurgeClaim(claim.claimToken())) {
                return false;
            }
            purgeDataRepository.deleteProjectChildren(claim.projectId());
            project.redactAsPurged(now());
            purgeRepository.flush();
            return true;
        }));
    }

    private void markFailure(PurgeClaim claim, RuntimeException exception) {
        transactionTemplate.executeWithoutResult(status -> {
            Project project = purgeRepository.findByIdForUpdate(claim.projectId()).orElse(null);
            if (project == null || !project.ownsRetentionPurgeClaim(claim.claimToken())) {
                return;
            }
            int attempts = project.getRetentionPurgeAttempts();
            String error = redactedError(exception);
            if (attempts >= MAX_ATTEMPTS) {
                project.markRetentionPurgeFailed(null, error);
                meterRegistry.counter("bukae.project.retention.purge.retry_limit").increment();
                log.error("project retention purge retry limit reached: project_id={} attempts={} error_type={}",
                        claim.projectId(), attempts, error);
            } else {
                project.markRetentionPurgeFailed(nextAttemptAt(attempts), error);
                log.warn("project retention purge failed: project_id={} attempts={} error_type={}",
                        claim.projectId(), attempts, error);
            }
            purgeRepository.flush();
        });
    }

    private boolean isManualClaimable(Project project, LocalDateTime now) {
        if (project.getRetentionExpiresAt() == null || project.getRetentionExpiresAt().isAfter(now)) {
            return false;
        }
        if (project.getRetentionStatus() == ProjectRetentionStatus.PURGING) {
            return project.getRetentionPurgeClaimedAt() != null
                    && project.getRetentionPurgeClaimedAt().isBefore(now.minus(STALE_LEASE));
        }
        return project.getRetentionStatus() == ProjectRetentionStatus.ACTIVE
                || project.getRetentionStatus() == ProjectRetentionStatus.PURGE_FAILED;
    }

    private LocalDateTime nextAttemptAt(int attempts) {
        int exponent = Math.max(0, Math.min(attempts - 1, 7));
        long delay = Math.min(MAX_RETRY_SECONDS, BASE_RETRY_SECONDS * (1L << exponent));
        return now().plusSeconds(delay);
    }

    private String redactedError(RuntimeException exception) {
        String error = exception.getClass().getSimpleName();
        return error.length() > 120 ? error.substring(0, 120) : error;
    }

    private LocalDateTime now() {
        return LocalDateTime.ofInstant(applicationClock.instant(), ApplicationClockConfig.SEOUL_ZONE);
    }

    private record PurgeClaim(UUID projectId, UUID userId, UUID claimToken, boolean alreadyPurged) {
    }
}
