package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.request.CreateGenerationRequest;
import com.java.bukae.project.dto.response.GenerationResponse;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BriefVersionRepository;
import com.java.bukae.project.repository.GeneratedArtifactRepository;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.GenerationViewRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.InOrder;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class ProjectGenerationServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private ProjectEventRepository projectEventRepository;
    @Mock
    private BriefVersionRepository briefVersionRepository;
    @Mock
    private GenerationRequestRepository generationRequestRepository;
    @Mock
    private GeneratedArtifactRepository generatedArtifactRepository;
    @Mock
    private GenerationViewRepository generationViewRepository;
    @Mock
    private TemporalWorkflowGateway temporalWorkflowGateway;

    @InjectMocks
    private ProjectGenerationService projectGenerationService;

    @Test
    @DisplayName("generation 생성은 승인된 브리프를 기준으로 request를 만들고 Temporal signal을 발행해야 한다")
    void createGeneration_shouldCreateRequestAndSignalTemporal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(generationRequestRepository.save(any(GenerationRequest.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(GenerationView.create(fixture.project.getProjectId())));
        given(generationViewRepository.save(any(GenerationView.class))).willAnswer(invocation -> invocation.getArgument(0));

        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(fixture.briefVersion.getBriefVersionId(), "single", 1)
        );

        ArgumentCaptor<ProjectWorkflowCreateGenerationSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowCreateGenerationSignal.class);
        verify(temporalWorkflowGateway).requestGeneration(signalCaptor.capture());
        InOrder inOrder = inOrder(generationRequestRepository, generationViewRepository, projectViewRepository, temporalWorkflowGateway);
        inOrder.verify(generationRequestRepository).save(any(GenerationRequest.class));
        inOrder.verify(generationViewRepository).save(any(GenerationView.class));
        inOrder.verify(projectViewRepository, org.mockito.Mockito.atLeastOnce()).save(any(ProjectView.class));
        inOrder.verify(temporalWorkflowGateway).requestGeneration(any(ProjectWorkflowCreateGenerationSignal.class));

        assertThat(response.generationStatus()).isEqualTo(GenerationStatus.PREPARING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.GENERATION_IN_PROGRESS.name());
        assertThat(signalCaptor.getValue().briefVersionId()).isEqualTo(fixture.briefVersion.getBriefVersionId());
    }

    @Test
    @DisplayName("generation Temporal signal은 트랜잭션 커밋 이후에만 발행해야 한다")
    void createGeneration_shouldDispatchTemporalSignalAfterCommit() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(generationRequestRepository.save(any(GenerationRequest.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(GenerationView.create(fixture.project.getProjectId())));
        given(generationViewRepository.save(any(GenerationView.class))).willAnswer(invocation -> invocation.getArgument(0));

        TransactionSynchronizationManager.initSynchronization();
        try {
            projectGenerationService.createGeneration(
                    fixture.project.getProjectId(),
                    fixture.userId,
                    new CreateGenerationRequest(fixture.briefVersion.getBriefVersionId(), "single", 1)
            );

            verify(temporalWorkflowGateway, never()).requestGeneration(any(ProjectWorkflowCreateGenerationSignal.class));

            List<TransactionSynchronization> synchronizations = TransactionSynchronizationManager.getSynchronizations();
            assertThat(synchronizations).hasSize(1);
            synchronizations.get(0).afterCommit();

            ArgumentCaptor<ProjectWorkflowCreateGenerationSignal> signalCaptor =
                    ArgumentCaptor.forClass(ProjectWorkflowCreateGenerationSignal.class);
            verify(temporalWorkflowGateway).requestGeneration(signalCaptor.capture());
            assertThat(signalCaptor.getValue().generationRequestId()).isNotNull();
            assertThat(signalCaptor.getValue().briefVersionId()).isEqualTo(fixture.briefVersion.getBriefVersionId());
        } finally {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    @DisplayName("generation 생성은 최종 기획안 확정 전 단계에서는 시작하지 않아야 한다")
    void createGeneration_shouldRejectBeforeBriefIsReady() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));

        assertThatThrownBy(() -> projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(fixture.briefVersion.getBriefVersionId(), "single", 1)
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("최종 기획안 확정이 완료된 뒤");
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

        GenerationResponse response = projectGenerationService.getGeneration(
                fixture.project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                fixture.userId
        );

        assertThat(response.guidePreview()).containsEntry("hook_strategy", "문제 제기형");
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

    private static class Fixture {
        private UUID userId;
        private Project project;
        private BriefVersion briefVersion;

        private static Fixture create() {
            Fixture fixture = new Fixture();
            fixture.userId = UUID.randomUUID();
            fixture.project = Project.create(fixture.userId, "테스트");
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

    private static void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
