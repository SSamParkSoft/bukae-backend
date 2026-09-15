package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.project.dto.request.CreateReferenceTemplatePreparationRequest;
import com.java.bukae.project.dto.response.ReferenceTemplatePreparationResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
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
class ProjectReferenceTemplatePreparationServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private ReferenceTemplatePreparationRepository preparationRepository;
    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private AccountLifecycleFence lifecycleFence;
    @Mock
    private PlanAccessService planAccessService;

    @InjectMocks
    private ProjectReferenceTemplatePreparationService service;

    @Test
    @DisplayName("기존 Pro project의 템플릿 준비는 resource grant admission과 durable signal을 함께 저장해야 한다")
    void createPreparation_shouldPersistAndEnqueueWorkflowSignal() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "레퍼런스 템플릿");
        BenchmarkAnalysis analysis = completedAnalysis(project.getProjectId());
        setAuditFields(project);
        setAuditFields(analysis);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findById(analysis.getBenchmarkAnalysisId())).willReturn(Optional.of(analysis));
        given(preparationRepository.findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                any(),
                any(),
                any()
        )).willReturn(Optional.empty());
        given(preparationRepository.save(any(ReferenceTemplatePreparation.class)))
                .willAnswer(invocation -> {
                    ReferenceTemplatePreparation preparation = invocation.getArgument(0);
                    setAuditFields(preparation);
                    return preparation;
                });

        ReferenceTemplatePreparationResponse response = service.createPreparation(
                project.getProjectId(),
                userId,
                new CreateReferenceTemplatePreparationRequest(analysis.getBenchmarkAnalysisId(), "narration")
        );

        ArgumentCaptor<ReferenceTemplatePreparation> preparationCaptor =
                ArgumentCaptor.forClass(ReferenceTemplatePreparation.class);
        ArgumentCaptor<ProjectWorkflowPrepareReferenceTemplateSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowPrepareReferenceTemplateSignal.class);
        verify(preparationRepository).save(preparationCaptor.capture());
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());
        verify(planAccessService).admit(
                userId,
                PlanOperationType.REFERENCE_TEMPLATE,
                preparationCaptor.getValue().getPreparationId(),
                PlanResourceType.PROJECT,
                project.getProjectId(),
                true
        );

        assertThat(response.status()).isEqualTo(ReferenceTemplatePreparationStatus.PREPARING.name());
        assertThat(response.benchmarkAnalysisId()).isEqualTo(analysis.getBenchmarkAnalysisId());
        assertThat(preparationCaptor.getValue().getStatus()).isEqualTo(ReferenceTemplatePreparationStatus.PREPARING);
        assertThat(preparationCaptor.getValue().getRequestPayload()).containsEntry("scriptSourceChoice", "narration");
        assertThat(signalCaptor.getValue().preparationId()).isEqualTo(preparationCaptor.getValue().getPreparationId());
        assertThat(signalCaptor.getValue().benchmarkAnalysisId()).isEqualTo(analysis.getBenchmarkAnalysisId());
        assertThat(signalCaptor.getValue().scriptSourceChoice()).isEqualTo("narration");
    }

    @Test
    @DisplayName("템플릿 준비 생성은 다른 스크립트 소스의 기존 preparation을 재사용하지 않는다")
    void createPreparation_shouldNotReuseExistingPreparationWithDifferentScriptSourceChoice() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "레퍼런스 템플릿");
        BenchmarkAnalysis analysis = completedAnalysis(project.getProjectId());
        ReferenceTemplatePreparation existing = ReferenceTemplatePreparation.create(
                project.getProjectId(),
                analysis.getBenchmarkAnalysisId(),
                Map.of(
                        "benchmarkAnalysisId", analysis.getBenchmarkAnalysisId().toString(),
                        "scriptSourceChoice", "subtitle"
                )
        );
        setAuditFields(project);
        setAuditFields(analysis);
        setAuditFields(existing);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findById(analysis.getBenchmarkAnalysisId())).willReturn(Optional.of(analysis));
        given(preparationRepository.findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                any(),
                any(),
                any()
        )).willReturn(Optional.of(existing));
        given(preparationRepository.save(any(ReferenceTemplatePreparation.class)))
                .willAnswer(invocation -> {
                    ReferenceTemplatePreparation preparation = invocation.getArgument(0);
                    setAuditFields(preparation);
                    return preparation;
                });

        ReferenceTemplatePreparationResponse response = service.createPreparation(
                project.getProjectId(),
                userId,
                new CreateReferenceTemplatePreparationRequest(analysis.getBenchmarkAnalysisId(), "narration")
        );

        ArgumentCaptor<ProjectWorkflowPrepareReferenceTemplateSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowPrepareReferenceTemplateSignal.class);
        verify(preparationRepository).save(any(ReferenceTemplatePreparation.class));
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.status()).isEqualTo(ReferenceTemplatePreparationStatus.PREPARING.name());
        assertThat(signalCaptor.getValue().scriptSourceChoice()).isEqualTo("narration");
    }

    @Test
    @DisplayName("템플릿 준비 응답은 씬 콘티 준비 결과 필드를 보존해야 한다")
    void response_shouldExposeSceneAdaptationDraftPayload() {
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.create(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Map.of("scriptSourceChoice", "narration")
        );
        setAuditFields(preparation);
        preparation.complete(Map.of(
                "displayFramework", Map.of("theme", "scene_conti"),
                "slots", List.of(),
                "sourceMappings", List.of(),
                "replacementDirectives", List.of(Map.of(
                        "sceneNumber", 1,
                        "term", "순옥이"
                )),
                "sceneAdaptationDrafts", List.of(Map.of(
                        "sceneNumber", 1,
                        "sceneRole", "hook",
                        "referenceScript", "5만 2천원 나오셨습니다.",
                        "adaptedScriptDraft", "5만 2천원 나오셨습니다."
                )),
                "adaptedScenes", List.of(Map.of(
                        "sceneNumber", 1,
                        "script", "5만 2천원 나오셨습니다."
                )),
                "generationContext", Map.of("mode", "scene_conti")
        ));

        ReferenceTemplatePreparationResponse response = ReferenceTemplatePreparationResponse.from(preparation);

        assertThat(response.replacementDirectives()).hasSize(1);
        assertThat(response.replacementDirectives().getFirst()).containsEntry("term", "순옥이");
        assertThat(response.sceneAdaptationDrafts()).hasSize(1);
        assertThat(response.sceneAdaptationDrafts().getFirst())
                .containsEntry("sceneRole", "hook")
                .containsEntry("referenceScript", "5만 2천원 나오셨습니다.");
        assertThat(response.adaptedScenes()).hasSize(1);
        assertThat(response.adaptedScenes().getFirst()).containsEntry("script", "5만 2천원 나오셨습니다.");
    }

    @Test
    @DisplayName("완료되지 않은 benchmark analysis는 템플릿 준비에 사용할 수 없다")
    void createPreparation_shouldRejectIncompleteBenchmarkAnalysis() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "레퍼런스 템플릿");
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.PROCESSING)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findById(analysis.getBenchmarkAnalysisId())).willReturn(Optional.of(analysis));

        assertThatThrownBy(() -> service.createPreparation(
                project.getProjectId(),
                userId,
                new CreateReferenceTemplatePreparationRequest(analysis.getBenchmarkAnalysisId(), "subtitle")
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("완료된 benchmark analysis");

        verify(preparationRepository, never()).save(any());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowPrepareReferenceTemplateSignal.class));
    }

    private BenchmarkAnalysis completedAnalysis(UUID projectId) {
        return BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .analysisVersion("temporal.benchmark.v3")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of("hook", "problem"))
                .benchmarkDna(Map.of("pace", "fast"))
                .riskReport(Map.of())
                .analysisRawPayload(Map.of("normalized_analysis_tabs", Map.of()))
                .completedAt(LocalDateTime.now())
                .build();
    }

    private static void setAuditFields(Object entity) {
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "createdAt", LocalDateTime.now());
        org.springframework.test.util.ReflectionTestUtils.setField(entity, "updatedAt", LocalDateTime.now());
    }
}
