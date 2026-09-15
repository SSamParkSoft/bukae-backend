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
    private ProjectCommandReservationService commandReservationService;
    @Mock
    private ReferenceCaptureUrlHydrator referenceCaptureUrlHydrator;
    @Mock
    private AccountLifecycleFence lifecycleFence;
    @Mock
    private PlanAccessService planAccessService;

    @InjectMocks
    private ProjectGenerationService projectGenerationService;

    @Test
    @DisplayName("기존 Pro project의 generation은 resource grant admission으로 만료 후에도 시작할 수 있어야 한다")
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
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());
        verify(planAccessService).admit(
                eq(fixture.userId),
                eq(PlanOperationType.GENERATION),
                any(UUID.class),
                eq(PlanResourceType.PROJECT),
                eq(fixture.project.getProjectId()),
                eq(true)
        );
        InOrder inOrder = inOrder(generationRequestRepository, generationViewRepository, projectViewRepository, projectWorkflowOutboxService);
        inOrder.verify(generationRequestRepository).save(any(GenerationRequest.class));
        inOrder.verify(generationViewRepository).save(any(GenerationView.class));
        inOrder.verify(projectViewRepository, org.mockito.Mockito.atLeastOnce()).save(any(ProjectView.class));
        inOrder.verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowCreateGenerationSignal.class));

        assertThat(response.generationStatus()).isEqualTo(GenerationStatus.PREPARING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.GENERATION_IN_PROGRESS.name());
        assertThat(signalCaptor.getValue().briefVersionId()).isEqualTo(fixture.briefVersion.getBriefVersionId());
    }

    @Test
    @DisplayName("direct benchmark generation은 완료 분석을 서버에서 검증하고 versioned signal과 idempotency metadata를 남겨야 한다")
    void createGeneration_shouldStartDirectBenchmarkWithVersionedSignalAndIdempotencyMetadata() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        UUID benchmarkAnalysisId = UUID.randomUUID();
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(benchmarkAnalysisId)
                .projectId(fixture.project.getProjectId())
                .analysisVersion("benchmark.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of("hook", "proof"))
                .benchmarkDna(Map.of("pace", "fast"))
                .riskReport(Map.of())
                .build();

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(benchmarkAnalysisRepository.findById(benchmarkAnalysisId)).willReturn(Optional.of(analysis));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(), fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(generationRequestRepository.save(any(GenerationRequest.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(GenerationView.create(fixture.project.getProjectId())));
        given(generationViewRepository.save(any(GenerationView.class))).willAnswer(invocation -> invocation.getArgument(0));

        String idempotencyKey = "direct-benchmark-1";
        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                CreateGenerationRequest.directBenchmark(benchmarkAnalysisId),
                idempotencyKey
        );

        ArgumentCaptor<GenerationRequest> requestCaptor = ArgumentCaptor.forClass(GenerationRequest.class);
        ArgumentCaptor<ProjectWorkflowCreateGenerationSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowCreateGenerationSignal.class);
        verify(generationRequestRepository).save(requestCaptor.capture());
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture(), eq(idempotencyKey + ":" + requestCaptor.getValue().getReferenceTemplatePayload().get("directRequestHash")));
        verify(planAccessService).admit(
                fixture.userId,
                PlanOperationType.GENERATION,
                requestCaptor.getValue().getGenerationRequestId(),
                PlanResourceType.PROJECT,
                fixture.project.getProjectId(),
                true
        );

        assertThat(response.generationMode()).isEqualTo("DIRECT_BENCHMARK_V1");
        assertThat(response.benchmarkAnalysisId()).isEqualTo(benchmarkAnalysisId);
        assertThat(requestCaptor.getValue().getReferenceTemplatePayload())
                .containsEntry("directSourceType", "BENCHMARK")
                .containsEntry("directOutputProfile", "SHOOTING_GUIDE_SCRIPT_V1")
                .containsEntry("directPayloadVersion", "direct-benchmark-generation.v1")
                .containsEntry("directIdempotencyKey", idempotencyKey)
                .containsKey("directRequestHash");
        assertThat(signalCaptor.getValue().generationMode()).isEqualTo("DIRECT_BENCHMARK_V1");
        assertThat(signalCaptor.getValue().payloadVersion()).isEqualTo("direct-benchmark-generation.v1");
        assertThat(signalCaptor.getValue().sourceType()).isEqualTo("BENCHMARK");
        assertThat(signalCaptor.getValue().outputProfile()).isEqualTo("SHOOTING_GUIDE_SCRIPT_V1");
    }

    @Test
    @DisplayName("direct benchmark generation idempotency hash가 다르면 기존 key를 재사용하지 않아야 한다")
    void createGeneration_shouldRejectDirectBenchmarkWhenIdempotencyHashDiffers() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        GenerationRequest existing = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "DIRECT_BENCHMARK_V1",
                1,
                "mvp.prompt.v1",
                "template.route.v1",
                SelectedCreationMode.STANDARD,
                UUID.randomUUID(),
                fixture.project.getPlatformType(),
                null,
                Map.of(
                        "directSourceType", "BENCHMARK",
                        "directOutputProfile", "SHOOTING_GUIDE_SCRIPT_V1",
                        "directPayloadVersion", "direct-benchmark-generation.v1",
                        "directIdempotencyKey", "direct-replay-1",
                        "directRequestHash", "hash-for-replay"
                )
        );
        existing.updateStatus(GenerationStatus.PREPARING);
        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findDirectByProjectIdAndGenerationModeAndIdempotencyKey(
                fixture.project.getProjectId(), "DIRECT_BENCHMARK_V1", "direct-replay-1"
        )).willReturn(Optional.of(existing));

        CreateGenerationRequest request = CreateGenerationRequest.directBenchmark(existing.getBenchmarkAnalysisId());
        assertThatThrownBy(() -> projectGenerationService.createGeneration(
                fixture.project.getProjectId(), fixture.userId, request, "direct-replay-1"
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("다른 direct benchmark generation");

        verify(planAccessService, never()).admit(any(), any(), any(), any(), any(), anyBoolean());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowCreateGenerationSignal.class), anyString());
    }

    @Test
    @DisplayName("direct benchmark generation idempotency replay는 기존 request를 반환하고 plan admission/signal을 중복 생성하지 않아야 한다")
    void createGeneration_shouldReplayDirectBenchmarkByIdempotencyKey() {
        Fixture fixture = Fixture.create();
        UUID benchmarkAnalysisId = UUID.randomUUID();
        String idempotencyKey = "direct-replay-1";
        GenerationRequest existing = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "DIRECT_BENCHMARK_V1",
                1,
                "mvp.prompt.v1",
                "template.route.v1",
                SelectedCreationMode.STANDARD,
                benchmarkAnalysisId,
                fixture.project.getPlatformType(),
                null,
                Map.of(
                        "directSourceType", "BENCHMARK",
                        "directOutputProfile", "SHOOTING_GUIDE_SCRIPT_V1",
                        "directPayloadVersion", "direct-benchmark-generation.v1",
                        "directIdempotencyKey", idempotencyKey,
                        "directRequestHash", directRequestHash(fixture.project.getProjectId(), benchmarkAnalysisId)
                )
        );
        existing.updateStatus(GenerationStatus.PREPARING);
        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findDirectByProjectIdAndGenerationModeAndIdempotencyKey(
                fixture.project.getProjectId(), "DIRECT_BENCHMARK_V1", idempotencyKey
        )).willReturn(Optional.of(existing));

        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                CreateGenerationRequest.directBenchmark(benchmarkAnalysisId),
                idempotencyKey
        );

        assertThat(response.generationRequestId()).isEqualTo(existing.getGenerationRequestId());
        verify(planAccessService, never()).admit(any(), any(), any(), any(), any(), anyBoolean());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowCreateGenerationSignal.class), anyString());
        verify(generationRequestRepository, never()).save(any(GenerationRequest.class));
    }

    @Test
    @DisplayName("project platform snapshot이 없는 resume은 compatibility 누락 허용과 무관하게 C001로 거절해야 한다")
    void createGeneration_shouldRejectResumeWithoutProjectPlatformSnapshot() {
        Fixture fixture = Fixture.create();
        Project projectWithoutSnapshot = Project.create(fixture.userId, "기존 프로젝트");
        projectWithoutSnapshot.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        projectWithoutSnapshot.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        given(projectRetentionGuard.requireOwnedAndAccessible(projectWithoutSnapshot.getProjectId(), fixture.userId))
                .willReturn(projectWithoutSnapshot);

        assertThatThrownBy(() -> projectGenerationService.createGeneration(
                projectWithoutSnapshot.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(null, null, null, null, null, null, null, null)
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("project platform snapshot이 없어");
        verify(generationRequestRepository, never()).save(any(GenerationRequest.class));
    }

    @Test
    @DisplayName("generation platform이 project immutable snapshot과 다르면 C001로 거절해야 한다")
    void createGeneration_shouldRejectTamperedPlatform() {
        Fixture fixture = Fixture.create();
        given(projectRetentionGuard.requireOwnedAndAccessible(fixture.project.getProjectId(), fixture.userId))
                .willReturn(fixture.project);

        assertThatThrownBy(() -> projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(null, null, null, ProjectPlatformType.TIKTOK,
                        null, null, null, null)
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("platform snapshot이 일치하지 않습니다");
        verify(generationRequestRepository, never()).save(any(GenerationRequest.class));
    }

    @Test
    @DisplayName("reference_template generation은 preparation ID와 사용자 payload를 request와 signal에 전달해야 한다")
    void createGeneration_shouldPropagateReferenceTemplateContext() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        UUID benchmarkAnalysisId = UUID.randomUUID();
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.create(
                fixture.project.getProjectId(),
                benchmarkAnalysisId,
                Map.of("benchmarkAnalysisId", benchmarkAnalysisId.toString())
        );
        preparation.complete(Map.of("generationContext", Map.of("template", "ready")));
        setAuditFields(preparation);
        UUID submissionId = UUID.randomUUID();
        given(benchmarkAnalysisRepository.findById(benchmarkAnalysisId)).willReturn(Optional.of(
                BenchmarkAnalysis.builder()
                        .benchmarkAnalysisId(benchmarkAnalysisId)
                        .projectId(fixture.project.getProjectId())
                        .benchmarkSubmissionId(submissionId)
                        .analysisVersion("test")
                        .status(BenchmarkAnalysisStatus.COMPLETED)
                        .benchmarkProfile(Map.of())
                        .benchmarkDna(Map.of())
                        .riskReport(Map.of())
                        .build()
        ));
        given(benchmarkSubmissionRepository.findById(submissionId)).willReturn(Optional.of(
                BenchmarkSubmission.builder()
                        .benchmarkSubmissionId(submissionId)
                        .projectId(fixture.project.getProjectId())
                        .platformType(BenchmarkPlatformType.INSTAGRAM)
                        .build()
        ));

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(referenceTemplatePreparationRepository.findByPreparationIdAndProjectId(
                preparation.getPreparationId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(preparation));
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

        Map<String, Object> referencePayload = Map.of(
                "slotInputs", List.of(Map.of("slotKey", "product_name", "value", "새 제품"))
        );
        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(
                        fixture.briefVersion.getBriefVersionId(),
                        "single",
                        1,
                        ProjectPlatformType.INSTAGRAM,
                        "reference_template",
                        benchmarkAnalysisId,
                        preparation.getPreparationId(),
                        referencePayload
                )
        );

        ArgumentCaptor<GenerationRequest> requestCaptor = ArgumentCaptor.forClass(GenerationRequest.class);
        ArgumentCaptor<ProjectWorkflowCreateGenerationSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowCreateGenerationSignal.class);
        verify(generationRequestRepository).save(requestCaptor.capture());
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.selectedCreationMode()).isEqualTo("reference_template");
        assertThat(response.benchmarkAnalysisId()).isEqualTo(benchmarkAnalysisId);
        assertThat(response.referenceTemplatePreparationId()).isEqualTo(preparation.getPreparationId());
        assertThat(requestCaptor.getValue().getSelectedCreationMode()).isEqualTo(SelectedCreationMode.REFERENCE_TEMPLATE);
        assertThat(requestCaptor.getValue().getReferenceTemplatePayload()).isEqualTo(referencePayload);
        assertThat(signalCaptor.getValue().selectedCreationMode()).isEqualTo("reference_template");
        assertThat(signalCaptor.getValue().benchmarkAnalysisId()).isEqualTo(benchmarkAnalysisId);
        assertThat(signalCaptor.getValue().referenceTemplatePreparationId()).isEqualTo(preparation.getPreparationId());
        assertThat(signalCaptor.getValue().referenceTemplatePayload()).isEqualTo(referencePayload);
    }

    @Test
    @DisplayName("진행 중인 동일 generation 생성 재요청은 기존 request를 반환하고 signal을 다시 보내지 않아야 한다")
    void createGeneration_shouldReturnExistingRequestForDuplicateInFlightGeneration() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        GenerationRequest generationRequest = GenerationRequest.create(
                fixture.project.getProjectId(),
                fixture.briefVersion.getBriefVersionId(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(GenerationStatus.PREPARING);
        setAuditFields(generationRequest);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(generationRequest));

        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(fixture.briefVersion.getBriefVersionId(), "single", 1)
        );

        verify(planAccessService, never()).admit(any(), any(), any(), any(), any(), anyBoolean());

        assertThat(response.generationRequestId()).isEqualTo(generationRequest.getGenerationRequestId());
        assertThat(response.generationStatus()).isEqualTo(GenerationStatus.PREPARING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.GENERATION_IN_PROGRESS.name());
        verify(generationRequestRepository, never()).save(any(GenerationRequest.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowCreateGenerationSignal.class));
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
    @DisplayName("retryable generation 실패 후 생성 재시도는 새 generation request를 만들 수 있어야 한다")
    void createGeneration_shouldAllowRetryableGenerationFailure() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        fixture.project.updateActiveBriefVersion(fixture.briefVersion.getBriefVersionId());
        fixture.project.markFailed("generation_guide_contract_failed", "촬영가이드 생성 중 시간 배분이 맞지 않았습니다.");

        GenerationView generationView = GenerationView.create(fixture.project.getProjectId());
        generationView.updateFailure(
                UUID.randomUUID(),
                GenerationStatus.FAILED,
                "generation_guide_contract_failed",
                "촬영가이드 생성 중 시간 배분이 맞지 않았습니다.",
                true,
                "다시 시도해 주세요.",
                "generation",
                LocalDateTime.parse("2026-05-18T10:15:30"),
                "촬영가이드 생성 중 시간 배분이 맞지 않았습니다."
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(generationViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(generationView));
        given(briefVersionRepository.findByBriefVersionIdAndProjectId(
                fixture.briefVersion.getBriefVersionId(),
                fixture.project.getProjectId()
        )).willReturn(Optional.of(fixture.briefVersion));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(generationRequestRepository.save(any(GenerationRequest.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectEventRepository.save(any())).willAnswer(invocation -> invocation.getArgument(0));
        given(generationViewRepository.save(any(GenerationView.class))).willAnswer(invocation -> invocation.getArgument(0));

        GenerationResponse response = projectGenerationService.createGeneration(
                fixture.project.getProjectId(),
                fixture.userId,
                new CreateGenerationRequest(fixture.briefVersion.getBriefVersionId(), "single", 1)
        );

        verify(projectWorkflowOutboxService).enqueue(any(ProjectWorkflowCreateGenerationSignal.class));
        assertThat(response.failure()).isNull();
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.GENERATION_IN_PROGRESS.name());
        assertThat(response.generationStatus()).isEqualTo(GenerationStatus.PREPARING.name());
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
