package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSceneTranscriptsResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkAnalysisView;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectBenchmarkServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;

    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private ProjectStorageAssetService projectStorageAssetService;
    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock
    private CreditService creditService;
    @Mock
    private CreditCostPolicy creditCostPolicy;

    @InjectMocks
    private ProjectBenchmarkService projectBenchmarkService;

    @Test
    @DisplayName("벤치마크 제출 시 URL 정규화, 플랫폼 판별, 상태 전이를 함께 처리해야 한다")
    void submitBenchmark_shouldPersistSubmissionAndUpdateProject() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://www.youtube.com/shorts/abcd1234?feature=share");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        ArgumentCaptor<ProjectWorkflowSubmitBenchmarkSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitBenchmarkSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());
        verify(creditService).deductCredit(any(), any(), any(), any());

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.YOUTUBE.name());
        assertThat(response.submissionStatus()).isEqualTo("ANALYZING");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BENCHMARK_ANALYZING.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.BENCHMARK_ANALYSIS.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("https://www.youtube.com/shorts/abcd1234?feature=share");
        assertThat(signalCaptor.getValue().platformType()).isEqualTo(BenchmarkPlatformType.YOUTUBE.name());
    }

    @Test
    @DisplayName("공유 파라미터가 붙은 단일 YouTube 영상 URL은 허용해야 한다")
    void submitBenchmark_shouldAcceptSingleYoutubeVideoWithShareQuery() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://youtu.be/abcd1234?t=12&si=share-token");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.YOUTUBE.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("https://youtu.be/abcd1234?t=12&si=share-token");
        verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
    }

    @Test
    @DisplayName("Instagram reels 단일 영상 URL은 허용해야 한다")
    void submitBenchmark_shouldAcceptInstagramReelsContentUrl() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://www.instagram.com/reels/DY53OSKyhuD/");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.INSTAGRAM.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("https://www.instagram.com/reels/DY53OSKyhuD/");
        verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
    }

    @Test
    @DisplayName("Instagram 채널의 reels 목록 URL은 workflow dispatch 전에 차단해야 한다")
    void submitBenchmark_shouldRejectInstagramProfileReelsUrlBeforeWorkflowDispatch() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectBenchmarkService.submitBenchmark(
                project.getProjectId(),
                userId,
                new SubmitBenchmarkRequest("https://www.instagram.com/iowe.uu/reels/")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("개별 영상 URL");

        verify(benchmarkSubmissionRepository, never()).save(any(BenchmarkSubmission.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
    }

    @Test
    @DisplayName("YouTube 채널 URL은 workflow dispatch 전에 차단해야 한다")
    void submitBenchmark_shouldRejectYoutubeChannelUrlBeforeWorkflowDispatch() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectBenchmarkService.submitBenchmark(
                project.getProjectId(),
                userId,
                new SubmitBenchmarkRequest("https://www.youtube.com/@gugugaga-0oo0")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("개별 영상 URL");

        verify(benchmarkSubmissionRepository, never()).save(any(BenchmarkSubmission.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
    }

    @Test
    @DisplayName("YouTube 유사 도메인은 플랫폼으로 오탐하지 않고 차단해야 한다")
    void submitBenchmark_shouldRejectLookalikeYoutubeHostBeforeWorkflowDispatch() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectBenchmarkService.submitBenchmark(
                project.getProjectId(),
                userId,
                new SubmitBenchmarkRequest("https://notyoutube.com/watch?v=abcd1234")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("지원하지 않는 벤치마크 플랫폼");

        verify(benchmarkSubmissionRepository, never()).save(any(BenchmarkSubmission.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
    }

    @Test
    @DisplayName("동일 normalized URL의 완료 분석이 있어도 캐시를 재사용하지 않고 새 분석을 요청해야 한다")
    void submitBenchmark_shouldRequestAnalysisEvenWhenReusableCacheExists() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://www.youtube.com/shorts/cached");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        verify(creditService).deductCredit(any(), any(), any(), any());
        verify(creditService, never()).settleCredit(any(), any(Long.class));

        verify(benchmarkAnalysisRepository, never()).findReusableAnalysesByCacheKey(any(), any(), any(), any(), any());
        verify(benchmarkAnalysisRepository, never()).save(any(BenchmarkAnalysis.class));
        verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));

        assertThat(response.submissionStatus()).isEqualTo("ANALYZING");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BENCHMARK_ANALYZING.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.BENCHMARK_ANALYSIS.name());
    }

    @Test
    @DisplayName("완료 분석이 있어도 캐시 키 조건에 맞지 않으면 새 분석을 요청해야 한다")
    void submitBenchmark_shouldRequestAnalysisWhenReusableCacheMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("https://www.youtube.com/shorts/stale");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowSubmitBenchmarkSignal.class));
        assertThat(response.submissionStatus()).isEqualTo("ANALYZING");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.BENCHMARK_ANALYZING.name());
    }

    @Test
    @DisplayName("fixture 벤치마크 제출 시 정식 submission으로 저장하고 FIXTURE 플랫폼으로 처리해야 한다")
    void submitBenchmark_shouldAcceptFixtureSource() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        SubmitBenchmarkRequest request = new SubmitBenchmarkRequest("fixture://product-hook-proof-fastcut");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.save(any(BenchmarkSubmission.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> {
            Project saved = invocation.getArgument(0);
            setAuditFields(saved);
            return saved;
        });
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(ProjectView.from(project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));

        BenchmarkSubmissionResponse response = projectBenchmarkService.submitBenchmark(project.getProjectId(), userId, request);

        ArgumentCaptor<ProjectWorkflowSubmitBenchmarkSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitBenchmarkSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.platformType()).isEqualTo(BenchmarkPlatformType.FIXTURE.name());
        assertThat(response.normalizedSourceUrl()).isEqualTo("fixture://product-hook-proof-fastcut");
        assertThat(signalCaptor.getValue().platformType()).isEqualTo(BenchmarkPlatformType.FIXTURE.name());
        assertThat(signalCaptor.getValue().normalizedSourceUrl()).isEqualTo("fixture://product-hook-proof-fastcut");
    }

    @Test
    @DisplayName("허용되지 않은 fixture id는 제출 단계에서 차단해야 한다")
    void submitBenchmark_shouldRejectUnknownFixtureSource() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        assertThatThrownBy(() -> projectBenchmarkService.submitBenchmark(
                project.getProjectId(),
                userId,
                new SubmitBenchmarkRequest("fixture://unknown-fixture")
        )).isInstanceOf(BusinessException.class)
                .hasMessageContaining("알 수 없는 benchmark fixture입니다.");
    }

    @Test
    @DisplayName("분석 조회는 분석이 없으면 pending 응답을 반환해야 한다")
    void getBenchmarkAnalysis_shouldReturnPendingWhenAnalysisMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);

        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.instagram.com/reel/abc",
                "https://www.instagram.com/reel/abc",
                BenchmarkPlatformType.INSTAGRAM
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.empty());

        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(project.getProjectId(), userId);

        assertThat(response.analysisStatus()).isEqualTo("PROCESSING");
        assertThat(response.analysisProgress()).containsEntry("stage", "queued");
        assertThat(response.analysisProgress()).containsEntry("stageTotal", 16);
        assertThat(response.readyForIntake()).isFalse();
    }

    @Test
    @DisplayName("분석 조회 응답은 normalized tabs를 top-level로 제공하고 public raw payload는 축소해야 한다")
    void getBenchmarkAnalysis_shouldExposeNormalizedTabsAndSlimPublicRawPayload() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        String thumbnailStorageKey = "users/" + userId + "/projects/" + project.getProjectId()
                + "/benchmark/submissions/" + submission.getBenchmarkSubmissionId() + "/thumbnail.jpg";
        String sourceVideoStorageKey = "users/" + userId + "/projects/" + project.getProjectId()
                + "/benchmark/submissions/" + submission.getBenchmarkSubmissionId() + "/source-video.mp4";
        String signedThumbnailUrl = "https://supabase.example/storage/v1/signed/thumbnail.jpg";
        String signedSourceVideoUrl = "https://supabase.example/storage/v1/signed/source-video.mp4";
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("gemini_direct_frontend_analysis.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(ContentCategory.PRODUCT_PROMOTION)
                .benchmarkProfile(Map.of("profile_summary", "빠른 데모형"))
                .benchmarkDna(Map.of("hook_model", "result_first"))
                .riskReport(Map.of("risk", "low"))
                .analysisRawPayload(Map.of(
                        "source_url", "https://www.youtube.com/shorts/demo",
                        "normalized_source_url", "https://www.youtube.com/shorts/demo",
                        "platform_type", "YOUTUBE",
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of(
                                        "metadata", Map.of("thumbnail_storage_key", thumbnailStorageKey),
                                        "video", Map.of(
                                                "status", "ready",
                                                "public_url", "https://expired.example/source-video.mp4",
                                                "storageKey", sourceVideoStorageKey
                                        )
                                ),
                                "thumbnail", Map.of(
                                        "storageKey", thumbnailStorageKey,
                                        "imageUrl", "https://expired.example/thumbnail.jpg"
                                ),
                                "structure", Map.of("scenes", List.of())
                        ),
                        "source_asset", Map.of(
                                "status", "ready",
                                "public_url", "https://expired.example/source-video.mp4",
                                "storage_key", sourceVideoStorageKey
                        ),
                        "analysis_evidence_summary", Map.of("headline", "훅"),
                        "benchmark_breakdown", Map.of("scenes", List.of()),
                        "scene_pacing_metrics", Map.of("cut_count", 4),
                        "generation_validation_context", Map.of("total_cuts", 4),
                        "benchmark_stage_timings", List.of(Map.of("name", "benchmark_analysis_total"))
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));
        given(projectStorageAssetService.createSignedAssetUrl(thumbnailStorageKey)).willReturn(signedThumbnailUrl);
        given(projectStorageAssetService.createSignedAssetUrl(sourceVideoStorageKey)).willReturn(signedSourceVideoUrl);

        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(project.getProjectId(), userId);

        assertThat(response.normalizedAnalysisTabs()).containsKey("structure");
        Map<String, Object> thumbnail = castMap(response.normalizedAnalysisTabs().get("thumbnail"));
        Map<String, Object> source = castMap(response.normalizedAnalysisTabs().get("source"));
        Map<String, Object> metadata = castMap(source.get("metadata"));
        Map<String, Object> video = castMap(source.get("video"));
        assertThat(thumbnail)
                .containsEntry("imageUrl", signedThumbnailUrl)
                .doesNotContainKeys("storageKey", "storage_key");
        assertThat(metadata)
                .containsEntry("thumbnail_url", signedThumbnailUrl)
                .doesNotContainKey("thumbnail_storage_key");
        assertThat(video)
                .containsEntry("status", "ready")
                .containsEntry("public_url", signedSourceVideoUrl)
                .doesNotContainKeys("storage_key", "storageKey");
        assertThat(response.analysisRawPayload()).containsEntry("platform_type", "YOUTUBE");
        assertThat(response.analysisRawPayload()).containsKey("scene_pacing_metrics");
        assertThat(response.analysisRawPayload()).doesNotContainKeys(
                "source_url",
                "normalized_source_url",
                "source_asset",
                "normalized_analysis_tabs",
                "analysis_evidence_summary",
                "benchmark_breakdown",
                "generation_validation_context",
                "benchmark_stage_timings"
        );
    }

    @Test
    @DisplayName("분석 조회는 source_asset storage_key fallback으로 source video signed URL을 갱신해야 한다")
    void getBenchmarkAnalysis_shouldRefreshSourceVideoFromSourceAssetStorageKey() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        String sourceVideoStorageKey = "users/" + userId + "/projects/" + project.getProjectId()
                + "/benchmark/submissions/" + submission.getBenchmarkSubmissionId() + "/source-video.mp4";
        String signedSourceVideoUrl = "https://supabase.example/storage/v1/signed/source-video-from-source-asset.mp4";
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("gemini_direct_frontend_analysis.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "source_url", "https://www.youtube.com/shorts/demo",
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of(
                                        "video", Map.of(
                                                "status", "ready",
                                                "public_url", "https://expired.example/source-video.mp4"
                                        ),
                                        "metadata", Map.of("source_url", "https://www.youtube.com/shorts/demo")
                                ),
                                "structure", Map.of("scenes", List.of())
                        ),
                        "source_asset", Map.of(
                                "status", "ready",
                                "public_url", "https://expired.example/source-video.mp4",
                                "storage_key", sourceVideoStorageKey
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));
        given(projectStorageAssetService.createSignedAssetUrl(sourceVideoStorageKey)).willReturn(signedSourceVideoUrl);

        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(project.getProjectId(), userId);

        Map<String, Object> source = castMap(response.normalizedAnalysisTabs().get("source"));
        Map<String, Object> video = castMap(source.get("video"));
        assertThat(video)
                .containsEntry("status", "ready")
                .containsEntry("public_url", signedSourceVideoUrl)
                .doesNotContainKeys("storage_key", "storageKey");
        assertThat(response.analysisRawPayload()).doesNotContainKey("source_asset");
    }

    @Test
    @DisplayName("분석 조회는 benchmark_assets.source_video storage_key fallback으로 source video signed URL을 갱신해야 한다")
    void getBenchmarkAnalysis_shouldRefreshSourceVideoFromBenchmarkAssetsStorageKey() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        String sourceVideoStorageKey = "users/" + userId + "/projects/" + project.getProjectId()
                + "/benchmark/submissions/" + submission.getBenchmarkSubmissionId() + "/source-video.mp4";
        String signedSourceVideoUrl = "https://supabase.example/storage/v1/signed/source-video-from-benchmark-assets.mp4";
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("gemini_direct_frontend_analysis.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "source_url", "https://www.youtube.com/shorts/demo",
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of(
                                        "video", Map.of(
                                                "status", "ready",
                                                "public_url", "https://expired.example/source-video.mp4"
                                        ),
                                        "metadata", Map.of("source_url", "https://www.youtube.com/shorts/demo")
                                ),
                                "structure", Map.of("scenes", List.of())
                        ),
                        "benchmark_assets", Map.of(
                                "source_video", Map.of("storage_key", sourceVideoStorageKey)
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));
        given(projectStorageAssetService.createSignedAssetUrl(sourceVideoStorageKey)).willReturn(signedSourceVideoUrl);

        BenchmarkAnalysisResponse response = projectBenchmarkService.getBenchmarkAnalysis(project.getProjectId(), userId);

        Map<String, Object> source = castMap(response.normalizedAnalysisTabs().get("source"));
        Map<String, Object> video = castMap(source.get("video"));
        assertThat(video)
                .containsEntry("status", "ready")
                .containsEntry("public_url", signedSourceVideoUrl)
                .doesNotContainKeys("storage_key", "storageKey");
        assertThat(response.analysisRawPayload()).doesNotContainKey("source_asset");
    }

    @Test
    @DisplayName("씬별 대본 조회는 분석이 없으면 unavailable 응답을 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldReturnPendingWhenAnalysisMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.empty());

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isFalse();
        assertThat(response.unavailableReason()).isEqualTo("BENCHMARK_ANALYSIS_NOT_COMPLETED");
        assertThat(response.sceneCount()).isZero();
        assertThat(response.scenes()).isEmpty();
    }

    @Test
    @DisplayName("완료 분석에 씬별 대본 계약 필드가 없으면 명시적으로 unavailable을 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldReturnUnavailableWhenCompletedAnalysisHasNoTranscriptPayload() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("gemini_direct_frontend_analysis.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of("metadata", Map.of("duration_sec", 30)),
                                "structure", Map.of("scenes", List.of(Map.of(
                                        "scene_number", 1,
                                        "scene_role", "hook",
                                        "scene_point", "훅"
                                )))
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isFalse();
        assertThat(response.unavailableReason()).isEqualTo("SCENE_TRANSCRIPTS_NOT_COLLECTED_FOR_ANALYSIS_VERSION");
        assertThat(response.totalDurationSec()).isEqualTo(30.0);
    }

    @Test
    @DisplayName("씬별 대본 조회는 잘못된 script tracks를 scene fallback 없이 unavailable로 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldRejectMalformedScriptTracksWithoutSceneFallback() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "benchmark_script_tracks", Map.of(
                                "version", "benchmark_script_tracks.v1",
                                "fixed_overlays", "malformed",
                                "narration_segments", List.of(),
                                "screen_text_events", List.of()
                        ),
                        "benchmark_scene_transcripts", Map.of(
                                "language", "ko",
                                "scenes", List.of(Map.of(
                                        "scene_number", 1,
                                        "spoken_transcript", "legacy scene fallback"
                                ))
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isFalse();
        assertThat(response.unavailableReason()).isEqualTo("SCENE_TRANSCRIPTS_NOT_COLLECTED_FOR_ANALYSIS_VERSION");
        assertThat(response.sceneCount()).isZero();
        assertThat(response.scenes()).isEmpty();
        assertThat(response.fixedOverlays()).isEmpty();
        assertThat(response.narrationSegments()).isEmpty();
        assertThat(response.screenTextEvents()).isEmpty();
    }

    @Test
    @DisplayName("유효한 v1 script tracks는 scene 목록 없이도 available 응답을 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldExposeValidTracksWithoutScenes() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of("benchmark_script_tracks", validScriptTracks()))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isTrue();
        assertThat(response.sceneCount()).isZero();
        assertThat(response.scenes()).isEmpty();
        assertThat(response.scriptTracksVersion()).isEqualTo("benchmark_script_tracks.v1");
        assertThat(response.transcriptMode()).isEqualTo("subtitle_dominant");
        assertThat(response.narrationSegments()).hasSize(1);
        assertThat(response.screenTextEvents()).hasSize(1);
    }

    @Test
    @DisplayName("씬별 대본 조회는 normalized scene_transcript를 typed DTO로 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldReturnAvailableScenesWhenTranscriptPayloadExists() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "benchmark_scene_transcripts", Map.of("language", "ko"),
                        "benchmark_script_tracks", validScriptTracks(),
                        "token_probe", Map.of(
                                "transcript_extraction", Map.of("pipeline_route", "subtitle_dominant")
                        ),
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of("metadata", Map.of("duration_sec", 13)),
                                "structure", Map.of("scenes", List.of(Map.of(
                                        "scene_number", 1,
                                        "scene_role", "hook",
                                        "time_range", "0~1초",
                                        "start_time_sec", 0,
                                        "end_time_sec", 1,
                                        "duration_sec", 1,
                                        "visual_summary", "라면을 들어 올리는 장면",
                                        "scene_transcript", Map.of(
                                                "spoken_transcript", "와, 진짜 한번만 이렇게 먹어보세요",
                                                "on_screen_text", List.of("고정자막 진짜 한번만"),
                                                "overlay_text", List.of("고정자막"),
                                                "display_script", "고정자막 진짜 한번만",
                                                "transcript_availability", "PRESENT",
                                                "confidence", "OBSERVED",
                                                "notes", ""
                                        )
                                )))
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isTrue();
        assertThat(response.sceneCount()).isEqualTo(1);
        assertThat(response.totalDurationSec()).isEqualTo(13.0);
        assertThat(response.transcriptMode()).isEqualTo("subtitle_dominant");
        assertThat(response.scriptTracksVersion()).isEqualTo("benchmark_script_tracks.v1");
        assertThat(response.fixedOverlays()).hasSize(1);
        assertThat(response.fixedOverlays().getFirst().text()).isEqualTo("고정자막");
        assertThat(response.narrationSegments()).singleElement()
                .extracting(segment -> segment.text())
                .isEqualTo("훅 발화");
        assertThat(response.screenTextEvents()).singleElement()
                .extracting(segment -> segment.text())
                .isEqualTo("훅 자막");
        assertThat(response.scenes().getFirst().sceneNumber()).isEqualTo(1);
        assertThat(response.scenes().getFirst().spokenTranscript()).isEqualTo("와, 진짜 한번만 이렇게 먹어보세요");
        assertThat(response.scenes().getFirst().onScreenText()).containsExactly("고정자막 진짜 한번만");
        assertThat(response.scenes().getFirst().overlayText()).containsExactly("고정자막");
        assertThat(response.scenes().getFirst().displayScript()).isEqualTo("진짜 한번만");
        assertThat(response.scenes().getFirst().displayScriptSource()).isEqualTo("narration");
        assertThat(response.scenes().getFirst().transcriptAvailability()).isEqualTo("PRESENT");
    }

    @Test
    @DisplayName("씬별 대본 조회는 transcript 전용 aggregate scene을 normalized 분석 scene보다 우선 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldPreferAggregateTranscriptScenesWhenPresent() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "benchmark_scene_transcripts", Map.of(
                                "language", "ko",
                                "scenes", List.of(
                                        Map.ofEntries(
                                                Map.entry("scene_number", 1),
                                                Map.entry("scene_role", "hook"),
                                                Map.entry("time_range", "00:00 - 00:03"),
                                                Map.entry("start_time_sec", 0),
                                                Map.entry("end_time_sec", 3),
                                                Map.entry("duration_sec", 3),
                                                Map.entry("visual_summary", "완성 컷"),
                                                Map.entry("spoken_transcript", "훅 발화"),
                                                Map.entry("spoken_transcript_inference", true),
                                                Map.entry("spoken_transcript_inference_reason", "음성 흐름과 화면 자막 근거를 함께 사용해 나레이션을 추론했어요."),
                                                Map.entry("spoken_transcript_inaccurate", true),
                                                Map.entry("spoken_transcript_inaccurate_reason", "AI가 부정확한 답변으로 응답했어요."),
                                                Map.entry("speech_recognition_transcript", "훅 발화 위스퍼 확인"),
                                                Map.entry("speech_recognition_evidence", List.of(Map.of(
                                                        "start_time_sec", 0.0,
                                                        "end_time_sec", 3.0,
                                                        "text", "훅 발화 위스퍼 확인",
                                                        "scope", "scene_local",
                                                        "wording_trusted", false
                                                ))),
                                                Map.entry("on_screen_text", List.of("훅 자막")),
                                                Map.entry("display_script", "훅 발화"),
                                                Map.entry("display_script_source", "narration"),
                                                Map.entry("transcript_availability", "PRESENT"),
                                                Map.entry("confidence", "OBSERVED"),
                                                Map.entry("notes", "")
                                        ),
                                        Map.ofEntries(
                                                Map.entry("scene_number", 2),
                                                Map.entry("scene_role", "proof_or_demo"),
                                                Map.entry("time_range", "00:03 - 00:08"),
                                                Map.entry("start_time_sec", 3),
                                                Map.entry("end_time_sec", 8),
                                                Map.entry("duration_sec", 5),
                                                Map.entry("visual_summary", "조리 단계"),
                                                Map.entry("spoken_transcript", "레시피 소개"),
                                                Map.entry("on_screen_text", List.of("레시피")),
                                                Map.entry("display_script", "레시피"),
                                                Map.entry("display_script_source", "subtitle"),
                                                Map.entry("transcript_availability", "PRESENT"),
                                                Map.entry("confidence", "OBSERVED"),
                                                Map.entry("notes", "")
                                        ),
                                        Map.ofEntries(
                                                Map.entry("scene_number", 3),
                                                Map.entry("scene_role", "reaction"),
                                                Map.entry("time_range", "00:08 - 00:10"),
                                                Map.entry("start_time_sec", 8),
                                                Map.entry("end_time_sec", 10),
                                                Map.entry("duration_sec", 2),
                                                Map.entry("visual_summary", "짧은 반응과 자막"),
                                                Map.entry("spoken_transcript", "와"),
                                                Map.entry("on_screen_text", List.of("가격 공개")),
                                                Map.entry("display_script", "와 / 가격 공개"),
                                                Map.entry("display_script_source", "mixed"),
                                                Map.entry("transcript_availability", "PRESENT"),
                                                Map.entry("confidence", "OBSERVED"),
                                                Map.entry("notes", "")
                                        )
                                )
                        ),
                        "benchmark_script_tracks", validScriptTracks(),
                        "normalized_analysis_tabs", Map.of(
                                "source", Map.of("metadata", Map.of("duration_sec", 38)),
                                "structure", Map.of("scenes", List.of(Map.of(
                                        "scene_number", 1,
                                        "scene_role", "proof_or_demo",
                                        "time_range", "00:00 - 00:38",
                                        "start_time_sec", 0,
                                        "end_time_sec", 38,
                                        "duration_sec", 38,
                                        "visual_summary", "분석용 큰 장면",
                                        "scene_transcript", Map.of(
                                                "spoken_transcript", "분석용 큰 대본",
                                                "on_screen_text", List.of("분석용 자막"),
                                                "display_script", "분석용 큰 대본",
                                                "display_script_source", "narration",
                                                "transcript_availability", "PRESENT",
                                                "confidence", "OBSERVED",
                                                "notes", ""
                                        )
                                )))
                        )
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isTrue();
        assertThat(response.sceneCount()).isEqualTo(3);
        assertThat(response.scenes().get(0).spokenTranscript()).isEqualTo("훅 발화");
        assertThat(response.scenes().get(0).spokenTranscriptInference()).isTrue();
        assertThat(response.scenes().get(0).spokenTranscriptInferenceReason())
                .isEqualTo("음성 흐름과 화면 자막 근거를 함께 사용해 나레이션을 추론했어요.");
        assertThat(response.scenes().get(0).spokenTranscriptInaccurate()).isTrue();
        assertThat(response.scenes().get(0).spokenTranscriptInaccurateReason())
                .isEqualTo("AI가 부정확한 답변으로 응답했어요.");
        assertThat(response.scenes().get(0).speechRecognitionTranscript()).isEqualTo("훅 발화 위스퍼 확인");
        assertThat(response.scenes().get(0).speechRecognitionEvidence()).hasSize(1);
        assertThat(response.scenes().get(0).speechRecognitionEvidence().get(0))
                .containsEntry("scope", "scene_local")
                .containsEntry("text", "훅 발화 위스퍼 확인");
        assertThat(response.scenes().get(1).spokenTranscript()).isEqualTo("레시피 소개");
        assertThat(response.scenes().get(0).displayScriptSource()).isEqualTo("narration");
        assertThat(response.scenes().get(1).displayScript()).isEqualTo("레시피");
        assertThat(response.scenes().get(1).displayScriptSource()).isEqualTo("subtitle");
        assertThat(response.scenes().get(2).displayScript()).isEqualTo("와 / 가격 공개");
        assertThat(response.scenes().get(2).displayScriptSource()).isEqualTo("mixed");
        assertThat(response.scenes().get(0).spokenTranscript()).isNotEqualTo("분석용 큰 대본");
    }

    @Test
    @DisplayName("씬별 대본 조회는 표시 스크립트가 없는 scene_context aggregate scene을 시각 맥락으로 반환해야 한다")
    void getBenchmarkSceneTranscripts_shouldReturnSceneContextWithoutDisplayScript() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://www.youtube.com/shorts/demo",
                "https://www.youtube.com/shorts/demo",
                BenchmarkPlatformType.YOUTUBE
        );
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of(
                        "benchmark_scene_transcripts", Map.of(
                                "language", "ko",
                                "scenes", List.of(
                                        Map.ofEntries(
                                                Map.entry("scene_number", 2),
                                                Map.entry("scene_role", "hook"),
                                                Map.entry("script_source", "scene_context"),
                                                Map.entry("time_range", "00:04 - 00:06"),
                                                Map.entry("start_time_sec", 4),
                                                Map.entry("end_time_sec", 6),
                                                Map.entry("duration_sec", 2),
                                                Map.entry("visual_summary", "짧은 화면 텍스트만 있는 장면"),
                                                Map.entry("spoken_transcript", ""),
                                                Map.entry("on_screen_text", List.of("요즘 좋은 AI들이 너무나도 많이")),
                                                Map.entry("display_script", ""),
                                                Map.entry("display_script_source", "none"),
                                                Map.entry("transcript_availability", "ABSENT"),
                                                Map.entry("confidence", "INFERRED"),
                                                Map.entry("notes", "시각 맥락만 있음")
                                        ),
                                        Map.ofEntries(
                                                Map.entry("scene_number", 3),
                                                Map.entry("scene_role", "proof_or_demo"),
                                                Map.entry("script_source", "narration"),
                                                Map.entry("time_range", "00:06 - 00:12"),
                                                Map.entry("start_time_sec", 6),
                                                Map.entry("end_time_sec", 12),
                                                Map.entry("duration_sec", 6),
                                                Map.entry("visual_summary", "나레이션이 이어지는 장면"),
                                                Map.entry("spoken_transcript", "요즘 좋은 AI들이 너무나도 많이 생겨났어요."),
                                                Map.entry("on_screen_text", List.of()),
                                                Map.entry("display_script", "요즘 좋은 AI들이 너무나도 많이 생겨났어요."),
                                                Map.entry("display_script_source", "narration"),
                                                Map.entry("transcript_availability", "PRESENT"),
                                                Map.entry("confidence", "OBSERVED"),
                                                Map.entry("notes", "")
                                        )
                                )
                        ),
                        "benchmark_script_tracks", validScriptTracks()
                ))
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(analysis));

        BenchmarkSceneTranscriptsResponse response = projectBenchmarkService.getBenchmarkSceneTranscripts(
                project.getProjectId(),
                userId
        );

        assertThat(response.available()).isTrue();
        assertThat(response.sceneCount()).isEqualTo(2);
        assertThat(response.scenes().getFirst().sceneNumber()).isEqualTo(2);
        assertThat(response.scenes().getFirst().scriptSource()).isEqualTo("scene_context");
        assertThat(response.scenes().getFirst().displayScript()).isBlank();
        assertThat(response.scenes().getFirst().displayScriptSource()).isEqualTo("none");
        assertThat(response.scenes().getFirst().visualSummary()).isEqualTo("짧은 화면 텍스트만 있는 장면");
        assertThat(response.scenes().get(1).sceneNumber()).isEqualTo(3);
        assertThat(response.scenes().get(1).scriptSource()).isEqualTo("narration");
        assertThat(response.scenes().get(1).displayScript())
                .isEqualTo("요즘 좋은 AI들이 너무나도 많이 생겨났어요.");
        assertThat(response.scenes().get(1).displayScriptSource()).isEqualTo("narration");
    }

    private Map<String, Object> validScriptTracks() {
        return Map.of(
                "version", "benchmark_script_tracks.v1",
                "transcript_mode", "subtitle_dominant",
                "fixed_overlays", List.of(Map.of(
                        "id", "overlay-1",
                        "type", "fixed",
                        "text", "고정자막",
                        "first_seen_sec", 0.0,
                        "appearance_start_secs", List.of(0.0),
                        "source_unit_ids", List.of("unit-1")
                )),
                "narration_segments", List.of(Map.of(
                        "id", "narration-1",
                        "start_time_sec", 0.0,
                        "end_time_sec", 1.0,
                        "text", "훅 발화",
                        "source_unit_ids", List.of("unit-1"),
                        "confidence", "OBSERVED"
                )),
                "screen_text_events", List.of(Map.of(
                        "id", "screen-1",
                        "start_time_sec", 0.0,
                        "end_time_sec", 1.0,
                        "text", "훅 자막",
                        "source_unit_ids", List.of("unit-1"),
                        "confidence", "OBSERVED"
                ))
        );
    }

    private void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> castMap(Object value) {
        return (Map<String, Object>) value;
    }
}
