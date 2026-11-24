package com.java.bukae.project.service;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.user.repository.plan.ProGiftGrantRepository;
import com.java.bukae.user.entity.plan.ProGiftGrant;
import com.java.bukae.user.repository.subscription.SubscriptionRepository;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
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
    private ProGiftGrantRepository gifts;

    @Mock
    private SubscriptionRepository subscriptionRepository;

    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;

    @Mock
    private ProjectStorageAssetService projectStorageAssetService;

    @Test
    @DisplayName("최종 generation이 실제 사용한 analysis와 완료 당시 Pro 플랜으로 snapshot을 고정한다")
    void captureOnProjectCompletion_shouldUseGenerationAnalysisAndProPlan() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                null, subscriptionRepository, null, new SimpleMeterRegistry(), gifts
        );
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "보관 프로젝트");
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 1, 10, 0);
        project.capturePlatformSnapshot(ProjectPlatformType.YOUTUBE);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, ProjectPlatformType.YOUTUBE, null, Map.of()
        );
        generationRequest.markCompleted(completedAt);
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
    void activeGiftAtCompletionCapturesProRetentionWithoutPaidSubscription() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                null, subscriptionRepository, null, new SimpleMeterRegistry(), gifts);
        Project project = Project.create(UUID.randomUUID(), "선물 이용 프로젝트");
        project.capturePlatformSnapshot(ProjectPlatformType.INSTAGRAM);
        LocalDateTime completedAt = LocalDateTime.of(2026, 11, 24, 10, 0);
        GenerationRequest request = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1, "prompt.v1", "route.v1",
                null, UUID.randomUUID(), ProjectPlatformType.INSTAGRAM, null, Map.of());
        request.markCompleted(completedAt);
        given(gifts.findActive(project.getUserId(), completedAt)).willReturn(Optional.of(ProGiftGrant.builder().build()));

        service.captureOnProjectCompletion(project, request);

        assertThat(project.getRetentionPlan()).isEqualTo(ProjectRetentionPlan.PRO);
        assertThat(project.getRetentionExpiresAt()).isEqualTo(completedAt.plusDays(60));
    }

    @Test
    @DisplayName("완료시점에 Pro가 아니면 Beta 30일 snapshot을 기록한다")
    void captureOnProjectCompletion_shouldUseBetaPlanWhenNoProEntitlement() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                null, subscriptionRepository, null, new SimpleMeterRegistry(), gifts
        );
        Project project = Project.create(UUID.randomUUID(), "Beta 보관 프로젝트");
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 1, 10, 0);
        project.capturePlatformSnapshot(ProjectPlatformType.INSTAGRAM);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId, ProjectPlatformType.INSTAGRAM, null, Map.of()
        );
        generationRequest.markCompleted(completedAt);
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
                null, subscriptionRepository, null, new SimpleMeterRegistry(), gifts
        );
        Project project = Project.create(UUID.randomUUID(), "검증 실패 프로젝트");
        project.capturePlatformSnapshot(ProjectPlatformType.INSTAGRAM);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, null, ProjectPlatformType.INSTAGRAM, null, Map.of()
        );

        assertThatThrownBy(() -> service.captureOnProjectCompletion(project, generationRequest))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("completedAt");
        assertThat(project.getRetentionAnalysisId()).isNull();
    }

    @Test
    @DisplayName("compatibility 기간에 explicit platform이 없으면 ACTIVE snapshot을 만들지 않는다")
    void captureOnProjectCompletion_shouldObserveMissingPlatformWithoutSnapshot() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                null, subscriptionRepository, null, new SimpleMeterRegistry(), gifts
        );
        Project project = Project.create(UUID.randomUUID(), "platform 누락 프로젝트");
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, null, null, null, Map.of()
        );
        generationRequest.markCompleted(LocalDateTime.of(2026, 7, 1, 10, 0));

        service.captureOnProjectCompletion(project, generationRequest);
        assertThat(project.getRetentionAnalysisId()).isNull();
        assertThat(project.getRetentionStatus()).isNull();
    }

    @Test
    @DisplayName("완료시 exact benchmark analysis display snapshot만 저장해야 한다")
    void captureOnProjectCompletion_shouldCaptureExactBenchmarkDisplaySnapshot() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                subscriptionRepository,
                projectStorageAssetService,
                new SimpleMeterRegistry(), gifts
        );
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "프로젝트 제목");
        project.capturePlatformSnapshot(ProjectPlatformType.YOUTUBE);
        UUID analysisId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 10, 0);
        String storageKey = "users/" + userId + "/projects/" + project.getProjectId() + "/benchmark/thumbnail.jpg";
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId,
                ProjectPlatformType.YOUTUBE, null, Map.of()
        );
        generationRequest.markCompleted(completedAt);
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(analysisId)
                .projectId(project.getProjectId())
                .analysisVersion("v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "normalized_analysis_tabs", Map.of(
                                "thumbnail", Map.of(
                                        "mainText", "  벤치마크   대표 문구  ",
                                        "storageKey", storageKey
                                )
                        )
                ))
                .completedAt(completedAt)
                .build();
        given(subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        any(), any(), any(), any()))
                .willReturn(false);
        given(benchmarkAnalysisRepository.findByBenchmarkAnalysisIdAndProjectId(analysisId, project.getProjectId()))
                .willReturn(Optional.of(analysis));
        given(projectStorageAssetService.isProjectScopedObjectPresent(userId, project.getProjectId(), storageKey))
                .willReturn(true);

        service.captureOnProjectCompletion(project, generationRequest);

        assertThat(project.getRetentionDisplayMainText()).isEqualTo("벤치마크 대표 문구");
        assertThat(project.getRetentionDisplayThumbnailStorageKey()).isEqualTo(storageKey);
    }

    @Test
    @DisplayName("완료시 storage object가 없으면 mainText만 저장하고 thumbnail은 추론하지 않아야 한다")
    void captureOnProjectCompletion_shouldKeepMissingThumbnailNullable() {
        ProjectRetentionSnapshotService service = new ProjectRetentionSnapshotService(
                benchmarkAnalysisRepository,
                subscriptionRepository,
                projectStorageAssetService,
                new SimpleMeterRegistry(), gifts
        );
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "프로젝트 제목");
        project.capturePlatformSnapshot(ProjectPlatformType.INSTAGRAM);
        UUID analysisId = UUID.randomUUID();
        LocalDateTime completedAt = LocalDateTime.of(2026, 7, 26, 10, 0);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "prompt.v1", "route.v1", null, analysisId,
                ProjectPlatformType.INSTAGRAM, null, Map.of()
        );
        generationRequest.markCompleted(completedAt);
        String storageKey = "users/" + userId + "/projects/" + project.getProjectId() + "/benchmark/thumbnail.jpg";
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(analysisId)
                .projectId(project.getProjectId())
                .analysisVersion("v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "normalized_analysis_tabs", Map.of(
                                "thumbnail", Map.of("mainText", "원본 대표 문구", "storageKey", storageKey)
                        )
                ))
                .completedAt(completedAt)
                .build();
        given(subscriptionRepository
                .existsByUserIdAndProductCodeInAndServiceStartAtLessThanEqualAndServiceEndAtGreaterThan(
                        any(), any(), any(), any()))
                .willReturn(false);
        given(benchmarkAnalysisRepository.findByBenchmarkAnalysisIdAndProjectId(analysisId, project.getProjectId()))
                .willReturn(Optional.of(analysis));
        given(projectStorageAssetService.isProjectScopedObjectPresent(userId, project.getProjectId(), storageKey))
                .willReturn(false);

        service.captureOnProjectCompletion(project, generationRequest);

        assertThat(project.getRetentionDisplayMainText()).isEqualTo("원본 대표 문구");
        assertThat(project.getRetentionDisplayThumbnailStorageKey()).isNull();
    }
}
