package com.java.bukae.project.service;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@ExtendWith(MockitoExtension.class)
class ProjectRetentionSnapshotServiceTest {

    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Test
    @DisplayName("최종 generation이 실제 사용한 analysis와 완료 당시 Pro 플랜으로 snapshot을 고정한다")
    void captureOnProjectCompletion_shouldUseGenerationAnalysisAndProPlan() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                benchmarkSubmissionRepository,
                subscriptionRepository
        );
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "보관 프로젝트");
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 1, 10, 0);
        BenchmarkAnalysis analysis = analysis(analysisId, project.getProjectId(), completedAt);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/used",
                "https://www.youtube.com/shorts/used",
                BenchmarkPlatformType.YOUTUBE
        );
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, null, Map.of()
        );

        given(benchmarkAnalysisRepository.findById(analysisId)).willReturn(Optional.of(analysis));
        given(benchmarkSubmissionRepository.findById(analysis.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));
        given(subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        any(), any(), any(), any()))
                .willReturn(true);

        service.captureOnProjectCompletion(project, generationRequest);

        assertThat(project.getRetentionAnalysisId()).isEqualTo(analysisId);
        assertThat(project.getRetentionPlan()).isEqualTo(ProjectRetentionPlan.PRO);
        assertThat(project.getRetentionStartedAt()).isEqualTo(completedAt);
        assertThat(project.getRetentionExpiresAt()).isEqualTo(completedAt.plusDays(60));
        assertThat(project.getRetentionStatus()).isEqualTo(ProjectRetentionStatus.ACTIVE);
    }

    @Test
    @DisplayName("완료시점에 Pro가 아니면 Beta 30일 snapshot을 기록한다")
    void captureOnProjectCompletion_shouldUseBetaPlanWhenNoProEntitlement() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                benchmarkSubmissionRepository,
                subscriptionRepository
        );
        Project project = Project.create(UUID.randomUUID(), "Beta 보관 프로젝트");
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 1, 10, 0);
        BenchmarkAnalysis analysis = analysis(analysisId, project.getProjectId(), completedAt);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(), "https://www.instagram.com/reel/used", "https://www.instagram.com/reel/used",
                BenchmarkPlatformType.INSTAGRAM
        );
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, null, Map.of()
        );

        given(benchmarkAnalysisRepository.findById(analysisId)).willReturn(Optional.of(analysis));
        given(benchmarkSubmissionRepository.findById(analysis.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));
        given(subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        any(), any(), any(), any()))
                .willReturn(false);

        service.captureOnProjectCompletion(project, generationRequest);

        assertThat(project.getRetentionPlan()).isEqualTo(ProjectRetentionPlan.BETA);
        assertThat(project.getRetentionExpiresAt()).isEqualTo(completedAt.plusDays(30));
    }

    @Test
    @DisplayName("completedAt 또는 지원하지 않는 platform이 없으면 snapshot을 확정하지 않는다")
    void captureOnProjectCompletion_shouldFailClosedForIncompleteEvidence() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                benchmarkSubmissionRepository,
                subscriptionRepository
        );
        Project project = Project.create(UUID.randomUUID(), "검증 실패 프로젝트");
        UUID analysisId = UUID.randomUUID();
        BenchmarkAnalysis analysis = analysis(analysisId, project.getProjectId(), null);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, null, Map.of()
        );
        given(benchmarkAnalysisRepository.findById(analysisId)).willReturn(Optional.of(analysis));

        assertThatThrownBy(() -> service.captureOnProjectCompletion(project, generationRequest))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("completedAt");
        assertThat(project.getRetentionAnalysisId()).isNull();
    }

    @Test
    @DisplayName("지원하지 않는 submission platform이면 snapshot을 확정하지 않는다")
    void captureOnProjectCompletion_shouldFailClosedForUnsupportedPlatform() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                benchmarkSubmissionRepository,
                subscriptionRepository
        );
        Project project = Project.create(UUID.randomUUID(), "지원 불가 platform 프로젝트");
        UUID analysisId = UUID.randomUUID();
        BenchmarkAnalysis analysis = analysis(
                analysisId, project.getProjectId(), LocalDateTime.of(2026, 7, 1, 10, 0));
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(), "https://example.com/video", "https://example.com/video",
                BenchmarkPlatformType.FIXTURE
        );
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, null, Map.of()
        );

        given(benchmarkAnalysisRepository.findById(analysisId)).willReturn(Optional.of(analysis));
        given(benchmarkSubmissionRepository.findById(analysis.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));

        assertThatThrownBy(() -> service.captureOnProjectCompletion(project, generationRequest))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("platform");
        assertThat(project.getRetentionAnalysisId()).isNull();
    }

    private BenchmarkAnalysis analysis(UUID analysisId, UUID projectId, LocalDateTime completedAt) {
        return BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(analysisId)
                .projectId(projectId)
                .benchmarkSubmissionId(UUID.randomUUID())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .completedAt(completedAt)
                .build();
    }
}
