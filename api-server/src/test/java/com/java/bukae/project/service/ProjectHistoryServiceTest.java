package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.ProjectHistoryItemResponse;
import com.java.bukae.project.dto.response.ProjectHistoryPageResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectRetentionPlan;
import com.java.bukae.project.entity.ProjectRetentionStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectHistoryQueryRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectHistoryServiceTest {

    @Mock
    private ProjectHistoryQueryRepository projectHistoryQueryRepository;
    @Mock
    private ProjectRetentionFeatureGate projectRetentionFeatureGate;
    @Mock
    private Clock applicationClock;
    @Mock
    private GenerationViewRepository generationViewRepository;
    @Mock
    private GeneratedArtifactRepository generatedArtifactRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;
    @Mock
    private ProjectStorageAssetService projectStorageAssetService;

    private ProjectHistoryService projectHistoryService;

    @BeforeEach
    void setUp() {
        projectHistoryService = new ProjectHistoryService(
                projectHistoryQueryRepository,
                generationViewRepository,
                generatedArtifactRepository,
                benchmarkAnalysisRepository,
                benchmarkSubmissionRepository,
                referenceCaptureUrlHydrator,
                projectStorageAssetService,
                projectRetentionFeatureGate,
                applicationClock
        );
    }

    @Test
    @DisplayName("완료 히스토리는 대표 썸네일, 메인 텍스트, 영상 길이를 포함해야 한다")
    void getCompletedHistory_shouldIncludeCardPreviewFields() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        Project project = Project.builder()
                .projectId(projectId)
                .userId(userId)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .title("프로젝트 제목")
                .benchmarkUrl("https://example.com/video")
                .retentionSourceGenerationRequestId(generationRequestId)
                .platformType(ProjectPlatformType.YOUTUBE)
                .retentionPlatformType(ProjectPlatformType.YOUTUBE)
                .retentionDisplayMainText("인스타 빠르게 성장하는 2가지 방법")
                .retentionDisplayThumbnailStorageKey("users/" + userId + "/projects/" + projectId + "/benchmark/thumbnail.jpg")
                .retentionStartedAt(java.time.LocalDateTime.of(2026, 7, 25, 9, 0))
                .retentionStatus(ProjectRetentionStatus.ACTIVE)
                .build();
        GenerationView generationView = GenerationView.builder()
                .projectId(projectId)
                .generationRequestId(generationRequestId)
                .generationStatus(GenerationStatus.COMPLETED)
                .build();
        Map<String, Object> guideContent = Map.of(
                "title", "가이드 대표 문구",
                "scenes", List.of(Map.of(
                        "title", "첫 씬",
                        "duration_sec", 4,
                        "reference_captures", List.of(Map.of(
                                "image_url", "https://supabase.example.test/storage/v1/object/sign/bukae-project-artifacts/expired.webp"
                        ))
                ))
        );
        Map<String, Object> hydratedGuide = Map.of(
                "title", "가이드 대표 문구",
                "scenes", List.of(Map.of(
                        "duration_sec", 4,
                        "reference_captures", List.of(Map.of(
                                "image_url", "https://storage.test/signed.webp"
                        ))
                ))
        );
        GeneratedArtifact artifact = GeneratedArtifact.create(
                generationRequestId,
                projectId,
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "projects/project-1/generations/generation-1/guide.json",
                null,
                null,
                Map.of("content", guideContent)
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkSubmissionId(UUID.randomUUID())
                .analysisVersion("v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "normalized_analysis_tabs", Map.of(
                                "thumbnail", Map.of("mainText", "인스타 빠르게 성장하는 2가지 방법")
                        )
                ))
                .build();
        BenchmarkSubmission submission = BenchmarkSubmission.builder()
                .benchmarkSubmissionId(UUID.randomUUID())
                .projectId(projectId)
                .sourceUrl("https://example.com/video")
                .status(com.java.bukae.project.entity.BenchmarkSubmissionStatus.COMPLETED)
                .submittedAt(java.time.LocalDateTime.now())
                .sourceDurationSec(67.4)
                .build();

        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(false);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-07-26T00:00:00Z"));
        given(projectHistoryQueryRepository.findCompletedHistory(
                any(), any(), any(), any(Boolean.TYPE), any(), any()
        )).willReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 5), 12));
        given(generationViewRepository.findById(projectId)).willReturn(Optional.of(generationView));
        given(generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                generationRequestId,
                projectId,
                GeneratedArtifactType.GUIDE_JSON
        )).willReturn(Optional.of(artifact));
        given(projectStorageAssetService.createSignedProjectAssetUrl(
                userId,
                projectId,
                "users/" + userId + "/projects/" + projectId + "/benchmark/thumbnail.jpg"
        )).willReturn("https://storage.test/signed.webp");

        ProjectHistoryPageResponse response = projectHistoryService.getCompletedHistory(userId, 0, 5);

        assertThat(response.items()).hasSize(1);
        assertThat(response.page()).isZero();
        assertThat(response.size()).isEqualTo(5);
        assertThat(response.totalElements()).isEqualTo(12);
        assertThat(response.totalPages()).isEqualTo(3);
        assertThat(response.hasPrevious()).isFalse();
        assertThat(response.hasNext()).isTrue();
        ProjectHistoryItemResponse item = response.items().getFirst();
        assertThat(item.thumbnailUrl()).isEqualTo("https://storage.test/signed.webp");
        assertThat(item.mainText()).isEqualTo("인스타 빠르게 성장하는 2가지 방법");
        assertThat(item.durationSeconds()).isEqualTo(4.0);
        verify(projectStorageAssetService).createSignedProjectAssetUrl(
                userId,
                projectId,
                "users/" + userId + "/projects/" + projectId + "/benchmark/thumbnail.jpg"
        );
    }

    @Test
    @DisplayName("완료 히스토리는 exact GUIDE_JSON root scenes duration을 유지해야 한다")
    void getCompletedHistory_shouldUseExactGuideRootSceneDuration() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        Project project = Project.builder()
                .projectId(projectId)
                .userId(userId)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .title("완료 프로젝트")
                .retentionSourceGenerationRequestId(generationRequestId)
                .retentionDisplayMainText("벤치마크 대표 문구")
                .platformType(ProjectPlatformType.INSTAGRAM)
                .retentionPlatformType(ProjectPlatformType.INSTAGRAM)
                .retentionStartedAt(java.time.LocalDateTime.of(2026, 7, 25, 9, 0))
                .retentionStatus(ProjectRetentionStatus.ACTIVE)
                .build();
        GenerationView generationView = GenerationView.builder()
                .projectId(projectId)
                .generationRequestId(generationRequestId)
                .generationStatus(GenerationStatus.COMPLETED)
                .build();
        Map<String, Object> guideContent = Map.of(
                "scenes", List.of(Map.of(
                        "title", "문제 장면",
                        "duration_sec", 4,
                        "reference_captures", List.of(Map.of("image_url", "https://expired.test/old"))
                ))
        );
        Map<String, Object> hydratedGuide = Map.of(
                "scenes", List.of(Map.of(
                        "title", "문제 장면",
                        "duration_sec", 4,
                        "reference_captures", List.of(Map.of(
                                "timestamp_sec", 2.0,
                                "label", "00:02",
                                "reason", "대표 장면"
                        ))
                ))
        );
        GeneratedArtifact artifact = GeneratedArtifact.create(
                generationRequestId,
                projectId,
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "guide.json",
                null,
                null,
                Map.of("content", guideContent)
        );

        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(false);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-07-26T00:00:00Z"));
        given(projectHistoryQueryRepository.findCompletedHistory(
                any(), any(), any(), any(Boolean.TYPE), any(), any()
        )).willReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 5), 1));
        given(generationViewRepository.findById(projectId)).willReturn(Optional.of(generationView));
        given(generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                generationRequestId,
                projectId,
                GeneratedArtifactType.GUIDE_JSON
        )).willReturn(Optional.of(artifact));
        ProjectHistoryPageResponse response = projectHistoryService.getCompletedHistory(userId, 0, 5);

        ProjectHistoryItemResponse item = response.items().getFirst();
        assertThat(item.thumbnailUrl()).isNull();
        assertThat(item.mainText()).isEqualTo("벤치마크 대표 문구");
        assertThat(item.durationSeconds()).isEqualTo(4.0);
        verify(projectStorageAssetService, org.mockito.Mockito.never())
                .createSignedProjectAssetUrl(any(), any(), any());
    }

    @Test
    @DisplayName("히스토리는 platform/sort와 snapshot 기준 positive remainingDays를 전달해야 한다")
    void getCompletedHistory_shouldUseFrozenHistoryContract() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        UUID analysisId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        java.time.LocalDateTime completedAt = java.time.LocalDateTime.of(2026, 7, 25, 9, 0);
        java.time.LocalDateTime expiresAt = java.time.LocalDateTime.of(2026, 7, 27, 9, 0);
        Project project = Project.builder()
                .projectId(projectId)
                .userId(userId)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .title("보관 프로젝트")
                .platformType(ProjectPlatformType.YOUTUBE)
                .retentionSourceGenerationRequestId(generationRequestId)
                .retentionPlatformType(ProjectPlatformType.YOUTUBE)
                .retentionAnalysisId(analysisId)
                .retentionPlan(ProjectRetentionPlan.PRO)
                .retentionStartedAt(completedAt)
                .retentionExpiresAt(expiresAt)
                .retentionStatus(ProjectRetentionStatus.ACTIVE)
                .build();
        GenerationView generationView = GenerationView.builder()
                .projectId(projectId)
                .generationRequestId(generationRequestId)
                .generationStatus(GenerationStatus.COMPLETED)
                .build();
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(analysisId)
                .projectId(projectId)
                .benchmarkSubmissionId(submissionId)
                .analysisVersion("v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .completedAt(completedAt)
                .build();
        BenchmarkSubmission submission = BenchmarkSubmission.builder()
                .benchmarkSubmissionId(submissionId)
                .projectId(projectId)
                .platformType(com.java.bukae.project.entity.BenchmarkPlatformType.YOUTUBE)
                .status(com.java.bukae.project.entity.BenchmarkSubmissionStatus.COMPLETED)
                .submittedAt(completedAt)
                .build();

        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(true);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-07-26T00:00:00Z"));
        given(projectHistoryQueryRepository.findCompletedHistory(
                eq(userId), eq("YOUTUBE"), eq("OLDEST"), eq(true), any(), eq(PageRequest.of(0, 5))
        )).willReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 5), 1));
        given(generationViewRepository.findById(projectId)).willReturn(Optional.of(generationView));
        ProjectHistoryPageResponse response = projectHistoryService.getCompletedHistory(
                userId,
                com.java.bukae.project.dto.ProjectHistoryPlatform.YOUTUBE,
                com.java.bukae.project.dto.ProjectHistorySort.OLDEST,
                0,
                5
        );

        ProjectHistoryItemResponse item = response.items().getFirst();
        assertThat(item.platformType()).isEqualTo("YOUTUBE");
        assertThat(item.analysisCompletedAt()).isEqualTo(completedAt);
        assertThat(item.retentionPlan()).isEqualTo("PRO");
        assertThat(item.expiresAt()).isEqualTo(expiresAt);
        assertThat(item.remainingDays()).isPositive();
        assertThat(item.retentionStatus()).isEqualTo("ACTIVE");
    }

    @Test
    @DisplayName("LEGACY_EXEMPT history는 All에만 노출되고 retention 필드를 추론하지 않아야 한다")
    void getCompletedHistory_shouldKeepLegacyExemptNullable() {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        UUID generationRequestId = UUID.randomUUID();
        java.time.LocalDateTime completedAt = java.time.LocalDateTime.of(2026, 7, 20, 9, 0);
        Project project = Project.builder()
                .projectId(projectId)
                .userId(userId)
                .status(ProjectStatus.COMPLETED)
                .currentStep(ProjectCurrentStep.RESULT)
                .title("legacy 프로젝트")
                .retentionSourceGenerationRequestId(generationRequestId)
                .retentionStartedAt(completedAt)
                .retentionStatus(ProjectRetentionStatus.LEGACY_EXEMPT)
                .build();

        given(projectRetentionFeatureGate.enforcementEnabled()).willReturn(true);
        given(applicationClock.instant()).willReturn(Instant.parse("2026-07-26T00:00:00Z"));
        given(projectHistoryQueryRepository.findCompletedHistory(
                eq(userId), eq(null), eq("NEWEST"), eq(true), any(), eq(PageRequest.of(0, 5))
        )).willReturn(new PageImpl<>(List.of(project), PageRequest.of(0, 5), 1));
        given(generationViewRepository.findById(projectId)).willReturn(Optional.empty());

        ProjectHistoryItemResponse item = projectHistoryService
                .getCompletedHistory(userId, null, null, 0, 5)
                .items()
                .getFirst();

        assertThat(item.generationRequestId()).isEqualTo(generationRequestId);
        assertThat(item.generationCompletedAt()).isEqualTo(completedAt);
        assertThat(item.platformType()).isNull();
        assertThat(item.retentionPlan()).isNull();
        assertThat(item.expiresAt()).isNull();
        assertThat(item.remainingDays()).isNull();
        assertThat(item.retentionStatus()).isEqualTo("LEGACY_EXEMPT");
    }
}
