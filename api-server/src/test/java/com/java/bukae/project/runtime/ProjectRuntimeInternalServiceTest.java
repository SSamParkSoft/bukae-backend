package com.java.bukae.project.runtime;

import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.response.PlanningExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ReferenceSelection;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.BriefViewRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.PlanningMessageRepository;
import com.java.bukae.project.repository.PlanningSessionRepository;
import com.java.bukae.project.repository.PlanningViewRepository;
import com.java.bukae.project.repository.ProductFactSheetRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceSelectionRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class ProjectRuntimeInternalServiceTest {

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
    private ReferenceSelectionRepository referenceSelectionRepository;
    @Mock
    private IntakeSubmissionRepository intakeSubmissionRepository;
    @Mock
    private ProductFactSheetRepository productFactSheetRepository;
    @Mock
    private PlanningSessionRepository planningSessionRepository;
    @Mock
    private PlanningMessageRepository planningMessageRepository;
    @Mock
    private PlanningViewRepository planningViewRepository;
    @Mock
    private BriefVersionRepository briefVersionRepository;
    @Mock
    private BriefViewRepository briefViewRepository;
    @Mock
    private GenerationRequestRepository generationRequestRepository;
    @Mock
    private GeneratedArtifactRepository generatedArtifactRepository;
    @Mock
    private GenerationViewRepository generationViewRepository;
    @Mock
    private BenchmarkExecutionContextAssembler benchmarkExecutionContextAssembler;
    @Mock
    private GenerationExecutionContextAssembler generationExecutionContextAssembler;

    private ProjectRuntimeInternalService projectRuntimeInternalService;

    @BeforeEach
    void setUp() {
        PlanningExecutionContextAssembler planningExecutionContextAssembler = new PlanningExecutionContextAssembler(
                planningMessageRepository,
                generationRequestRepository,
                generatedArtifactRepository
        );
        projectRuntimeInternalService = new ProjectRuntimeInternalService(
                projectRepository,
                projectViewRepository,
                projectEventRepository,
                benchmarkSubmissionRepository,
                benchmarkAnalysisRepository,
                benchmarkAnalysisViewRepository,
                referenceSelectionRepository,
                intakeSubmissionRepository,
                productFactSheetRepository,
                planningSessionRepository,
                planningMessageRepository,
                planningViewRepository,
                briefVersionRepository,
                briefViewRepository,
                generationRequestRepository,
                generatedArtifactRepository,
                generationViewRepository,
                benchmarkExecutionContextAssembler,
                planningExecutionContextAssembler,
                generationExecutionContextAssembler
        );
    }

    @Test
    @DisplayName("planning execution context는 최신 generation reviewer feedback과 variant scorecard를 포함해야 한다")
    void getPlanningExecutionContext_shouldIncludeLatestGenerationFeedback() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "테스트 프로젝트");

        BenchmarkAnalysis benchmarkAnalysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .analysisVersion("temporal.benchmark.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(ContentCategory.PRODUCT_PROMOTION)
                .benchmarkProfile(Map.of("profile_summary", "빠른 템포"))
                .benchmarkDna(Map.of("hook_model", "problem_first"))
                .riskReport(Map.of("risk_items", List.of()))
                .analysisRawPayload(Map.of("analysis_evidence_summary", Map.of("headline", "hook first")))
                .build();
        ReferenceSelection referenceSelection = ReferenceSelection.create(
                project.getProjectId(),
                benchmarkAnalysis.getBenchmarkAnalysisId(),
                List.of("hook_idea", "proof", "cta"),
                "proof를 강하게 참고"
        );
        IntakeSubmission intakeSubmission = IntakeSubmission.create(
                project.getProjectId(),
                ContentCategory.PRODUCT_PROMOTION,
                1,
                Map.of("product_name", "테스트 상품"),
                Map.of(
                        "raw_input_summary", "상품 홍보 영상",
                        "required_fields_completed", false,
                        "missing_fields", List.of("one_line_intro", "proof_points"),
                        "input_quality", Map.of("completeness_score", 0.33)
                )
        );
        ProductFactSheet factSheet = ProductFactSheet.create(
                project.getProjectId(),
                intakeSubmission.getIntakeSubmissionId(),
                ContentCategory.PRODUCT_PROMOTION,
                Map.of(
                        "product_name", "테스트 상품",
                        "target_customer", "1인가구",
                        "one_line_intro", "가볍게 꺼내 바로 쓰는 경험"
                )
        );
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "revise");
        BriefVersion briefVersion = BriefVersion.create(
                project.getProjectId(),
                planningSession.getPlanningSessionId(),
                1,
                BriefStatus.DRAFT,
                "temporal_planning",
                "테스트 브리프",
                Map.of("target_audience", "1인가구"),
                Map.of(),
                Map.of(),
                "planning 요약"
        );
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                briefVersion.getBriefVersionId(),
                "explore",
                3,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(com.java.bukae.project.entity.GenerationStatus.COMPLETED);

        GeneratedArtifact guideArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                project.getProjectId(),
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "guide.json",
                "/guide",
                "checksum-guide",
                Map.of(
                        "content",
                        Map.of(
                                "generation_quality_review",
                                Map.of(
                                        "approved", false,
                                        "verdict", "CTA가 약하고 proof가 너무 늦습니다.",
                                        "corrective_actions", List.of("CTA 문장을 더 직접적으로 바꿔라", "proof 장면을 앞당겨라"),
                                        "risk_flags", List.of("cta_clarity_risk")
                                ),
                                "generation_scorecard",
                                Map.of(
                                        "variant_id", "proof_push",
                                        "strengths", List.of("proof가 앞쪽에 배치됨"),
                                        "weaknesses", List.of("CTA 선명도 보강 필요")
                                ),
                                "script_payload",
                                Map.of(
                                        "scene_count", 3,
                                        "hook_line", "무거운 청소기, 꺼내기부터 지치지 않나요?"
                                ),
                                "variant_bundle",
                                Map.of(
                                        "selected_variant_id", "proof_push",
                                        "comparison_summary", "대표안은 근거 선행형입니다.",
                                        "selected_variant_scorecard", Map.of("variant_id", "proof_push"),
                                        "variants",
                                        List.of(
                                                Map.of(
                                                        "variant_id", "proof_push",
                                                        "title", "근거 선행형",
                                                        "focus", "proof-forward",
                                                        "overall_score", 0.84,
                                                        "scorecard",
                                                        Map.of(
                                                                "variant_id", "proof_push",
                                                                "strengths", List.of("proof가 앞쪽에 배치됨"),
                                                                "weaknesses", List.of("CTA 선명도 보강 필요"),
                                                                "traceability", Map.of("priority_dimensions", List.of("proof", "cta"))
                                                        ),
                                                        "quality_review",
                                                        Map.of(
                                                                "approved", false,
                                                                "verdict", "CTA가 약하다",
                                                                "corrective_actions", List.of("CTA 문장을 더 직접적으로 바꿔라"),
                                                                "risk_flags", List.of("cta_clarity_risk")
                                                        )
                                                )
                                        )
                                )
                        )
                )
        );
        GeneratedArtifact scriptArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                project.getProjectId(),
                GeneratedArtifactType.SCRIPT_MD,
                1,
                "script.md",
                "/script",
                "checksum-script",
                Map.of("content", "# script")
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                project.getProjectId(),
                BenchmarkAnalysisStatus.COMPLETED
        )).willReturn(Optional.of(benchmarkAnalysis));
        given(referenceSelectionRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(referenceSelection));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(intakeSubmission));
        given(productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(factSheet));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(planningSession));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(planningSession.getPlanningSessionId()))
                .willReturn(List.of(PlanningMessage.create(
                        planningSession.getPlanningSessionId(),
                        project.getProjectId(),
                        "user",
                        "revision_note",
                        "CTA를 더 직접적으로 바꿔줘",
                        null
                )));
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(briefVersion));
        given(generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(generationRequest));
        given(generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequest.getGenerationRequestId()))
                .willReturn(List.of(guideArtifact, scriptArtifact));

        PlanningExecutionContextResponse response = projectRuntimeInternalService.getPlanningExecutionContext(project.getProjectId());

        assertThat(response.latestGenerationFeedback()).containsEntry("generation_mode", "explore");
        assertThat(response.latestGenerationFeedback()).containsKey("generation_quality_review");
        assertThat(response.latestGenerationFeedback()).containsKey("variant_scorecard");
        assertThat(response.latestGenerationFeedback()).containsEntry("comparison_summary", "대표안은 근거 선행형입니다.");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("script_payload")).get("scene_count")).isEqualTo(3);
        assertThat(response.intakeContext()).containsEntry("required_fields_completed", false);
        assertThat((List<String>) response.intakeContext().get("missing_fields")).contains("one_line_intro", "proof_points");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("selected_variant_summary")).get("focus"))
                .isEqualTo("proof-forward");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("generation_quality_review")).get("verdict"))
                .isEqualTo("CTA가 약하고 proof가 너무 늦습니다.");
    }

    @Test
    @DisplayName("취소된 프로젝트의 benchmark 완료 콜백은 무시해야 한다")
    void completeBenchmarkAnalysis_shouldIgnoreCancelledProject() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "취소된 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        project.markCancelled("사용자가 프로젝트를 취소했습니다.");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        projectRuntimeInternalService.completeBenchmarkAnalysis(
                project.getProjectId(),
                new BenchmarkAnalysisCompleteRequest(
                        UUID.randomUUID(),
                        "temporal.benchmark.v1",
                        "PRODUCT_PROMOTION",
                        "hook",
                        "fast",
                        "subtitle",
                        "narration",
                        "problem-solution",
                        "20대",
                        List.of("hook"),
                        List.of("brand"),
                        Map.of(),
                        Map.of(),
                        Map.of(),
                        Map.of()
                )
        );

        verifyNoInteractions(benchmarkSubmissionRepository);
        verifyNoInteractions(benchmarkAnalysisRepository);
        verifyNoInteractions(projectViewRepository);
        verifyNoInteractions(projectEventRepository);
    }
}
