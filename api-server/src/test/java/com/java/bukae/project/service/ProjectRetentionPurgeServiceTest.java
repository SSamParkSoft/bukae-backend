package com.java.bukae.project.service;

import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.repository.ProjectRetentionPurgeDataRepository;
import com.java.bukae.project.repository.ProjectRetentionPurgeRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectRetentionPurgeServiceTest {

    private static final LocalDateTime NOW = LocalDateTime.of(2026, 7, 26, 9, 0);
    private static final Clock CLOCK = Clock.fixed(
            Instant.parse("2026-07-26T00:00:00Z"), ZoneOffset.UTC);

    @Mock private ProjectRetentionPurgeRepository purgeRepository;
    @Mock private ProjectRetentionPurgeDataRepository purgeDataRepository;
    @Mock private ProjectStorageAssetService storageAssetService;

    private ProjectRetentionPurgeService service;

    @BeforeEach
    void setUp() {
        service = new ProjectRetentionPurgeService(
                purgeRepository,
                purgeDataRepository,
                storageAssetService,
                new ImmediateTransactionManager(),
                CLOCK,
                new SimpleMeterRegistry(),
                true,
                20
        );
    }

    @Test
    void dueProject_shouldClaimDeleteChildrenAndLeaveRedactedTombstone() {
        Project project = expiredProject();
        given(purgeRepository.findDueForUpdateSkipLocked(any(), any(), anyInt()))
                .willReturn(List.of(project));
        given(purgeRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));

        assertThat(service.processDueBatch()).isEqualTo(1);

        assertThat(project.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGED);
        assertThat(project.getUserId()).isNotNull();
        assertThat(project.getRetentionPlan()).isEqualTo(ProjectRetentionPlan.BETA);
        assertThat(project.getRetentionStartedAt()).isNotNull();
        assertThat(project.getRetentionExpiresAt()).isNotNull();
        assertThat(project.getTitle()).isNull();
        assertThat(project.getBenchmarkUrl()).isNull();
        assertThat(project.getActiveWorkflowId()).isNull();
        assertThat(project.getRetentionAnalysisId()).isNull();
        assertThat(project.getRetentionDisplayMainText()).isNull();
        assertThat(project.getRetentionDisplayThumbnailStorageKey()).isNull();
        verify(storageAssetService).deleteCanonicalProjectAssets(project.getUserId(), project.getProjectId());
        verify(purgeDataRepository).deleteProjectChildren(project.getProjectId());
    }

    @Test
    void storageFailure_shouldKeepAccessBlockedAndScheduleBoundedRetry() {
        Project project = expiredProject();
        given(purgeRepository.findDueForUpdateSkipLocked(any(), any(), anyInt()))
                .willReturn(List.of(project));
        given(purgeRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));
        doThrow(new IllegalStateException("storage unavailable"))
                .when(storageAssetService).deleteCanonicalProjectAssets(any(), any());

        assertThat(service.processDueBatch()).isZero();

        assertThat(project.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGE_FAILED);
        assertThat(project.getRetentionPurgeAttempts()).isEqualTo(1);
        assertThat(project.getRetentionPurgeNextAttemptAt()).isEqualTo(NOW.plusSeconds(30));
        assertThat(project.getRetentionPurgeLastError()).isEqualTo("IllegalStateException");
        assertThat(project.getRetentionDisplayMainText()).isEqualTo("benchmark display");
        assertThat(project.getRetentionDisplayThumbnailStorageKey()).isNotNull();
        verify(purgeDataRepository, never()).deleteProjectChildren(any());
    }

    @Test
    void retryLimit_shouldStopAutomaticRetryAndEmitMetric() {
        Project project = expiredProject();
        org.springframework.test.util.ReflectionTestUtils.setField(project, "retentionPurgeAttempts", 9);
        given(purgeRepository.findDueForUpdateSkipLocked(any(), any(), anyInt()))
                .willReturn(List.of(project));
        given(purgeRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));
        doThrow(new IllegalStateException("storage unavailable"))
                .when(storageAssetService).deleteCanonicalProjectAssets(any(), any());
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        service = new ProjectRetentionPurgeService(
                purgeRepository, purgeDataRepository, storageAssetService,
                new ImmediateTransactionManager(), CLOCK, registry, true, 20);

        assertThat(service.processDueBatch()).isZero();

        assertThat(project.getRetentionPurgeAttempts()).isEqualTo(10);
        assertThat(project.getRetentionPurgeNextAttemptAt()).isNull();
        assertThat(registry.get("bukae.project.retention.purge.retry_limit").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void staleClaim_shouldBeReclaimedAfterCrashAndPurged() {
        Project project = expiredProject();
        project.claimRetentionPurge(UUID.randomUUID(), NOW.minusMinutes(11));
        org.springframework.test.util.ReflectionTestUtils.setField(
                project, "retentionPurgeClaimedAt", NOW.minusMinutes(11));
        given(purgeRepository.findDueForUpdateSkipLocked(any(), any(), anyInt()))
                .willReturn(List.of(project));
        given(purgeRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));

        assertThat(service.processDueBatch()).isEqualTo(1);
        assertThat(project.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGED);
    }

    @Test
    void lateFinalizeWithDifferentToken_shouldNotDeleteChildren() {
        Project project = expiredProject();
        given(purgeRepository.findDueForUpdateSkipLocked(any(), any(), anyInt()))
                .willReturn(List.of(project));
        given(purgeRepository.findByIdForUpdate(project.getProjectId()))
                .willAnswer(invocation -> {
                    project.claimRetentionPurge(UUID.randomUUID(), NOW);
                    return Optional.of(project);
                });

        assertThat(service.processDueBatch()).isZero();
        assertThat(project.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.PURGING);
        verify(purgeDataRepository, never()).deleteProjectChildren(any());
    }

    @Test
    void secondPurgeOfTombstone_shouldBeIdempotentSuccessWithoutStorageCall() {
        Project project = expiredProject();
        project.claimRetentionPurge(UUID.randomUUID(), NOW.minusMinutes(1));
        project.redactAsPurged(NOW);
        given(purgeRepository.findByIdForUpdate(project.getProjectId())).willReturn(Optional.of(project));

        assertThat(service.purgeOne(project.getProjectId())).isTrue();
        verify(storageAssetService, never()).deleteCanonicalProjectAssets(any(), any());
        verify(purgeDataRepository, never()).deleteProjectChildren(any());
    }

    @Test
    void disabledBatch_shouldNotClaimOrDelete() {
        service = new ProjectRetentionPurgeService(
                purgeRepository, purgeDataRepository, storageAssetService,
                new ImmediateTransactionManager(), CLOCK, new SimpleMeterRegistry(), false, 20);

        assertThat(service.processDueBatch()).isZero();
        verify(purgeRepository, never()).findDueForUpdateSkipLocked(any(), any(), anyInt());
    }

    private Project expiredProject() {
        Project project = Project.create(UUID.randomUUID(), "보관 프로젝트");
        project.cacheBenchmarkUrl("https://example.com/video");
        project.updateWorkflowBinding("workflow", "run");
        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        project.captureRetentionSnapshot(
                UUID.randomUUID(), ProjectPlatformType.YOUTUBE, null, ProjectRetentionPlan.BETA,
                NOW.minusDays(31), NOW.minusDays(1));
        project.captureRetentionDisplaySnapshot(
                "benchmark display",
                "users/" + project.getUserId() + "/projects/" + project.getProjectId() + "/thumbnail.jpg"
        );
        return project;
    }

    private static class ImmediateTransactionManager implements PlatformTransactionManager {
        @Override
        public TransactionStatus getTransaction(TransactionDefinition definition) {
            return new SimpleTransactionStatus();
        }

        @Override
        public void commit(TransactionStatus status) {
        }

        @Override
        public void rollback(TransactionStatus status) {
        }
    }
}
