package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.SelectedCreationMode;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.ArgumentMatchers.anyString;

@ExtendWith(MockitoExtension.class)
class ProjectGenerationServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private BriefVersionRepository briefVersionRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private GenerationRequestRepository generationRequestRepository;
    @Mock
    private GeneratedArtifactRepository generatedArtifactRepository;
    @Mock
    private GenerationViewRepository generationViewRepository;
    @Mock
    private ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock
    private ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;
    @Mock
    private AccountLifecycleFence lifecycleFence;
    @Mock
    private PlanAccessService planAccessService;

    @InjectMocks
    private ProjectGenerationService projectGenerationService;

    @Test
    void retiredCreationFailsBeforeAnyAdmissionOrMutation() {
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> projectGenerationService.createGeneration(UUID.randomUUID(), UUID.randomUUID(), null))
                .isInstanceOfSatisfying(BusinessException.class, error ->
                        org.assertj.core.api.Assertions.assertThat(error.getErrorCode()).isEqualTo(com.java.bukae.exception.ErrorCode.PROJECT_EXECUTION_RETIRED));
        org.mockito.Mockito.verifyNoInteractions(planAccessService, lifecycleFence, projectRepository);
    }

    @Test
    @DisplayName("generation 조회는 저장된 artifact에서 preview를 조합해 반환해야 한다")
    void getGeneration_shouldReturnGuideAndScriptPreview() {
        Fixture fixture = Fixture.create();
        GenerationRequest generationRequest = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(GenerationStatus.COMPLETED);
        setAuditFields(generationRequest);

        GeneratedArtifact guideArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                fixture.project.getProjectId(),
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "guide.json",
                "/guide",
                "checksum-guide",
                Map.of(
                        "content",
                        Map.of(
                                "hook_strategy", "문제 제기형",
                                "scenes", List.of(
                                        Map.of(
                                                "scene_no", 1,
                                                "title", "문제 장면",
                                                "visual", "소파 위 반려동물 털 클로즈업",
                                                "duration_sec", 4
                                        ),
                                        Map.of(
                                                "scene_no", 2,
                                                "title", "해결 장면",
                                                "visual", "청소기가 털을 흡입하는 장면",
                                                "duration_sec", 5
                                        )
                                ),
                                "script_markdown", "# script fallback",
                                "script_payload", Map.of("scene_count", 3),
                                "qa_surface", Map.of(
                                        "quality_gate", Map.of("passed", true),
                                        "scorecard_preview", Map.of("overall_score", 0.91)
                                ),
                                "evaluation_trace", Map.of("prompt_contract", "aligned"),
                                "latency_trace", Map.of("total_latency_ms", 2815),
                                "generation_scorecard", Map.of("variant_id", "balanced"),
                                "generation_quality_review", Map.of("approved", true, "verdict", "품질 양호"),
                                "variant_bundle", Map.of(
                                        "selected_variant_id", "balanced",
                                        "variants", List.of(Map.of("variant_id", "balanced", "overall_score", 0.91))
                                )
                        )
                )
        );
        GeneratedArtifact scriptArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                fixture.project.getProjectId(),
                GeneratedArtifactType.SCRIPT_MD,
                1,
                "script.md",
                "/script",
                "checksum-script",
                Map.of("content", "")
        );
        setAuditFields(guideArtifact);
        setAuditFields(scriptArtifact);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequest.getGenerationRequestId()))
                .willReturn(List.of(guideArtifact, scriptArtifact));
        given(referenceCaptureUrlHydrator.hydrateReferenceCaptureUrls(any(), any(), any()))
                .willAnswer(invocation -> invocation.getArgument(0));

        GenerationResponse response = projectGenerationService.getGeneration(
                fixture.project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                fixture.userId
        );

        assertThat(response.guidePreview()).containsEntry("hook_strategy", "문제 제기형");
        assertThat(response.guidePreview()).containsKey("scenes");
        assertThat(response.guidePreview().get("scenes")).isInstanceOf(List.class);
        List<?> scenes = (List<?>) response.guidePreview().get("scenes");
        assertThat(scenes).hasSize(2);
        assertThat(scenes.get(0)).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> firstScene = (Map<String, Object>) scenes.get(0);
        assertThat(firstScene)
                .containsEntry("scene_no", 1)
                .containsEntry("title", "문제 장면")
                .containsEntry("visual", "소파 위 반려동물 털 클로즈업")
                .containsEntry("duration_sec", 4)
                .doesNotContainKeys("sceneNo", "durationSec");
        assertThat(response.scriptPreview()).isEqualTo("# script fallback");
        assertThat(response.guideUrl()).isEqualTo("/guide");
        assertThat(response.scriptUrl()).isEqualTo("/script");
        assertThat(response.guidePreview()).containsKey("script_payload");
        assertThat(response.qaSurface()).containsKey("quality_gate");
        assertThat(response.evaluationTrace()).containsEntry("prompt_contract", "aligned");
        assertThat(response.latencyTrace()).containsEntry("total_latency_ms", 2815);
        assertThat(response.generationQualityReview()).containsEntry("verdict", "품질 양호");
        assertThat(response.variantBundle()).containsEntry("selected_variant_id", "balanced");
    }

    @Test
    @DisplayName("generation 조회는 project/generation ownership context로 legacy capture URL을 수화해야 한다")
    void getGeneration_shouldExposeHydratedLegacyCaptureWithOwnedContext() {
        Fixture fixture = Fixture.create();
        GenerationRequest generationRequest = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        setAuditFields(generationRequest);
        Map<String, Object> guideContent = Map.of(
                "scenes", List.of(Map.of(
                        "reference_captures", List.of(Map.of(
                                "image_url", "https://supabase.example.test/storage/v1/object/sign/bukae-project-artifacts/expired.webp"
                        ))
                ))
        );
        GeneratedArtifact guideArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                fixture.project.getProjectId(),
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "guide.json",
                "/guide",
                "checksum-guide",
                Map.of("content", guideContent)
        );
        setAuditFields(guideArtifact);
        Map<String, Object> hydratedGuide = Map.of(
                "scenes", List.of(Map.of(
                        "reference_captures", List.of(Map.of(
                                "image_url", "https://storage.test/fresh-signed.webp"
                        ))
                ))
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(), fixture.project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequest.getGenerationRequestId()))
                .willReturn(List.of(guideArtifact));
        given(referenceCaptureUrlHydrator.hydrateReferenceCaptureUrls(
                any(), eq(fixture.project.getProjectId()), eq(generationRequest.getGenerationRequestId())
        )).willReturn(hydratedGuide);
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.empty());

        GenerationResponse response = projectGenerationService.getGeneration(
                fixture.project.getProjectId(), generationRequest.getGenerationRequestId(), fixture.userId
        );

        verify(referenceCaptureUrlHydrator).hydrateReferenceCaptureUrls(
                any(), eq(fixture.project.getProjectId()), eq(generationRequest.getGenerationRequestId())
        );
        @SuppressWarnings("unchecked")
        Map<String, Object> scene = ((List<Map<String, Object>>) response.guidePreview().get("scenes")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> capture = ((List<Map<String, Object>>) scene.get("reference_captures")).getFirst();
        assertThat(capture).containsEntry("image_url", "https://storage.test/fresh-signed.webp");
    }

    @Test
    @DisplayName("generation 조회는 capture image_url이 제거되어도 나머지 scene 필드를 보존한다")
    void getGeneration_shouldSucceedWhenHydratorRemovesImageUrl() {
        Fixture fixture = Fixture.create();
        GenerationRequest generationRequest = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        setAuditFields(generationRequest);
        GeneratedArtifact guideArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                fixture.project.getProjectId(),
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "guide.json",
                "/guide",
                "checksum-guide",
                Map.of("content", Map.of(
                        "scenes", List.of(Map.of(
                                "title", "문제 장면",
                                "visual", "제품을 보여주는 클로즈업",
                                "reference_captures", List.of(Map.of("image_url", "https://expired.test/old"))
                        ))
                ))
        );
        setAuditFields(guideArtifact);
        Map<String, Object> hydratedGuide = Map.of(
                "scenes", List.of(Map.of(
                        "title", "문제 장면",
                        "visual", "제품을 보여주는 클로즈업",
                        "reference_captures", List.of(Map.of(
                                "timestamp_sec", 2.0,
                                "label", "00:02",
                                "reason", "대표 장면"
                        ))
                ))
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(), fixture.project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(generationRequest.getGenerationRequestId()))
                .willReturn(List.of(guideArtifact));
        given(referenceCaptureUrlHydrator.hydrateReferenceCaptureUrls(
                any(), eq(fixture.project.getProjectId()), eq(generationRequest.getGenerationRequestId())
        )).willReturn(hydratedGuide);
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.empty());

        GenerationResponse response = projectGenerationService.getGeneration(
                fixture.project.getProjectId(), generationRequest.getGenerationRequestId(), fixture.userId
        );

        @SuppressWarnings("unchecked")
        Map<String, Object> scene = ((List<Map<String, Object>>) response.guidePreview().get("scenes")).getFirst();
        @SuppressWarnings("unchecked")
        Map<String, Object> capture = ((List<Map<String, Object>>) scene.get("reference_captures")).getFirst();
        assertThat(scene)
                .containsEntry("title", "문제 장면")
                .containsEntry("visual", "제품을 보여주는 클로즈업");
        assertThat(capture)
                .doesNotContainKey("image_url")
                .containsEntry("timestamp_sec", 2.0)
                .containsEntry("label", "00:02")
                .containsEntry("reason", "대표 장면");
    }

    private static class Fixture {
        private UUID userId;
        private Project project;
        private BriefVersion briefVersion;

        private static Fixture create() {
            Fixture fixture = new Fixture();
            fixture.userId = UUID.randomUUID();
            fixture.project = Project.create(fixture.userId, "테스트");
            fixture.project.capturePlatformSnapshot(ProjectPlatformType.INSTAGRAM);
            fixture.briefVersion = BriefVersion.create(
                    fixture.project.getProjectId(),
                    UUID.randomUUID(),
                    1,
                    BriefStatus.APPROVED,
                    "temporal_planning",
                    "테스트 브리프",
                    Map.of(
                            "target_audience", "20~30대 1인가구",
                            "hook_direction", "문제 제기형",
                            "cta_direction", "상세페이지 클릭 유도"
                    ),
                    Map.of(),
                    Map.of(),
                    "planning 요약"
            );
            return fixture;
        }
    }

    private static String directRequestHash(UUID projectId, UUID benchmarkAnalysisId) {
        String canonicalRequest = "{\"sourceType\":\"BENCHMARK\","
                + "\"projectId\":\"" + projectId + "\","
                + "\"benchmarkAnalysisId\":\"" + benchmarkAnalysisId + "\","
                + "\"outputProfile\":\"SHOOTING_GUIDE_SCRIPT_V1\"}";
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(canonicalRequest.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
