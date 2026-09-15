package com.java.bukae.project.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.response.ProjectFailureRecordResponse;
import com.java.bukae.project.dto.internal.response.PlanningExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.PlanningResultPersistenceResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.BenchmarkTranscriptUnitTrace;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.GeneratedArtifact;
import com.java.bukae.project.entity.GeneratedArtifactType;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.ProductFactSheet;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.BenchmarkTranscriptUnitTraceRepository;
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
import com.java.bukae.project.repository.ProjectRuntimeCallbackReceiptRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.service.ProjectResponseAssembler;
import com.java.bukae.project.service.ProjectRetentionSnapshotService;
import com.java.bukae.project.service.ProjectRetentionGuard;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.entity.plan.PlanOperationType;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.plan.PlanAccessService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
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
    private ProjectRuntimeCallbackReceiptRepository callbackReceiptRepository;
    @Mock
    private BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    @Mock
    private BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    @Mock
    private BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;
    @Mock
    private BenchmarkTranscriptUnitTraceRepository benchmarkTranscriptUnitTraceRepository;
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
    private ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    @Mock
    private BenchmarkExecutionContextAssembler benchmarkExecutionContextAssembler;
    @Mock
    private GenerationExecutionContextAssembler generationExecutionContextAssembler;
    @Mock
    private ProductEventRecorder productEventRecorder;
    @Mock
    private PlanAccessService planAccessService;
    @Mock
    private AccountLifecycleFence lifecycleFence;
    @Mock
    private ProjectRetentionSnapshotService projectRetentionSnapshotService;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;

    private ProjectRuntimeInternalService projectRuntimeInternalService;

    @BeforeEach
    void setUp() {
        org.mockito.Mockito.lenient().when(projectRetentionGuard.allowRuntimeWrite(any(Project.class)))
                .thenReturn(true);
        org.mockito.Mockito.lenient().when(projectRepository.findByIdForUpdate(any(UUID.class)))
                .thenAnswer(invocation -> projectRepository.findById(invocation.getArgument(0)));
        org.mockito.Mockito.lenient().when(projectRepository.findUserIdByProjectId(any(UUID.class)))
                .thenReturn(Optional.of(UUID.randomUUID()));
        org.mockito.Mockito.lenient().when(generationRequestRepository.findForUpdateByGenerationRequestIdAndProjectId(
                        any(UUID.class), any(UUID.class)))
                .thenAnswer(invocation -> generationRequestRepository.findByGenerationRequestIdAndProjectId(
                        invocation.getArgument(0), invocation.getArgument(1)));
        org.mockito.Mockito.lenient().when(benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                        any(UUID.class), any(UUID.class)))
                .thenAnswer(invocation -> {
                    Optional<BenchmarkSubmission> owned = benchmarkSubmissionRepository.findByBenchmarkSubmissionIdAndProjectId(
                            invocation.getArgument(0), invocation.getArgument(1));
                    if (owned.isPresent()) {
                        return owned;
                    }
                    Optional<BenchmarkSubmission> byId = benchmarkSubmissionRepository.findById(invocation.getArgument(0));
                    if (byId.isPresent()) {
                        return byId;
                    }
                    return benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(
                                    invocation.getArgument(1))
                            .filter(candidate -> candidate.getBenchmarkSubmissionId().equals(invocation.getArgument(0)));
                });
        org.mockito.Mockito.lenient().when(benchmarkSubmissionRepository.findLatestByProjectIdForUpdate(any(UUID.class)))
                .thenAnswer(invocation -> benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(
                        invocation.getArgument(0)));
        org.mockito.Mockito.lenient().when(benchmarkSubmissionRepository.findByProjectIdAndStatusOrderBySubmittedAtDesc(
                        any(UUID.class), any(BenchmarkSubmissionStatus.class)))
                .thenAnswer(invocation -> benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(
                        invocation.getArgument(0)).map(List::of).orElseGet(List::of));
        PlanningExecutionContextAssembler planningExecutionContextAssembler = new PlanningExecutionContextAssembler(
                planningMessageRepository,
                generationRequestRepository,
                generatedArtifactRepository
        );
        projectRuntimeInternalService = new ProjectRuntimeInternalService(
                projectRepository,
                projectViewRepository,
                projectEventRepository,
                callbackReceiptRepository,
                benchmarkSubmissionRepository,
                benchmarkAnalysisRepository,
                benchmarkAnalysisViewRepository,
                benchmarkTranscriptUnitTraceRepository,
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
                referenceTemplatePreparationRepository,
                benchmarkExecutionContextAssembler,
                planningExecutionContextAssembler,
                generationExecutionContextAssembler,
                productEventRecorder,
                planAccessService,
                lifecycleFence,
                projectRetentionSnapshotService,
                projectRetentionGuard
        );
    }

    @Test
    @DisplayName("pt1_fast 질문 저장 메시지는 PT1 배치 이벤트로 구분되어야 한다")
    void upsertPlanningResult_shouldStorePt1QuestionBatchPayload() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "pt1_fast");
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                planningSession.getPlanningSessionId(),
                planningSession.getActiveAttemptId(),
                "pt1_fast",
                "WAITING_FOR_USER",
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(
                        Map.of(
                                "questionId", "q_core_subject",
                                "slotKey", "core_subject",
                                "question", "홍보할 자전거의 구체적인 모델명과 핵심 특징을 알려주세요."
                        ),
                        Map.of(
                                "questionId", "q_target_audience",
                                "slotKey", "target_audience",
                                "question", "이 자전거를 가장 먼저 설득해야 할 사람은 누구인가요?"
                        )
                ),
                Map.of(),
                Map.of("planning_surface", Map.of("mode", "pt1_fast")),
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt1 질문 수집",
                false,
                "temporal_planning",
                "상품홍보 기획에 필요한 핵심 질문을 준비했습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        ))
                .willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(briefVersionRepository.save(any(BriefVersion.class)))
                .willAnswer(invocation -> invocation.getArgument(0));
        given(briefViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request);

        ArgumentCaptor<PlanningMessage> messageCaptor = ArgumentCaptor.forClass(PlanningMessage.class);
        verify(planningMessageRepository).save(messageCaptor.capture());

        Map<String, Object> payload = messageCaptor.getValue().getPayload();
        assertThat(messageCaptor.getValue().getMessageType()).isEqualTo("clarifying_question");
        assertThat(payload)
                .containsEntry("event_type", "pt1_question_batch")
                .containsEntry("planning_mode", "pt1_fast")
                .containsEntry("question_scope", "batch")
                .containsEntry("question_count", 2)
                .containsEntry("question_id", "q_core_subject")
                .containsEntry("slot_key", "core_subject");
        assertThat((List<String>) payload.get("question_ids"))
                .containsExactly("q_core_subject", "q_target_audience");
    }

    @Test
    @DisplayName("planning session 없는 callback은 새 session을 만들지 않아야 한다")
    void upsertPlanningResult_shouldRejectCallbackWithoutExistingSession() {
        UUID userId = UUID.randomUUID();
        UUID attemptId = UUID.randomUUID();
        Project project = Project.create(userId, "attempt seed 프로젝트");
        project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                null,
                attemptId,
                "pt1_fast",
                "WAITING_FOR_USER",
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(Map.of("questionId", "q1", "slotKey", "core_subject", "question", "무엇을 홍보하나요?")),
                Map.of(),
                Map.of("planning_surface", Map.of("mode", "pt1_fast")),
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt1 질문 수집",
                false,
                "temporal_planning",
                "질문을 준비했습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        assertThatThrownBy(() -> projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT));

        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(callbackReceiptRepository, never()).saveAndFlush(any());
        verifyNoInteractions(planAccessService);
    }

    @Test
    @DisplayName("admission 없는 planning callback은 receipt와 결과를 저장하지 않아야 한다")
    void upsertPlanningResult_shouldRejectMissingAdmissionBeforeMutation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "missing admission 프로젝트");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(project.getProjectId(), "pt1_fast");
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                session.getPlanningSessionId(),
                session.getActiveAttemptId(),
                "pt1_fast",
                "WAITING_FOR_USER",
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "기획 요약",
                false,
                "temporal_planning",
                "질문을 준비했습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                session.getPlanningSessionId(), project.getProjectId())).willReturn(Optional.of(session));
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.PLAN_OPERATION_CONFLICT))
                .when(planAccessService).requireAdmitted(userId, session.getPlanningSessionId());

        assertThatThrownBy(() -> projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request))
                .isInstanceOfSatisfying(BusinessException.class, exception ->
                        assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT));

        verify(callbackReceiptRepository, never()).saveAndFlush(any());
        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(projectRepository, never()).save(any(Project.class));
    }

    @Test
    @DisplayName("revise 질문 저장 메시지는 PT2 단일 질문 이벤트로 구분되어야 한다")
    void upsertPlanningResult_shouldStorePt2QuestionPayload() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "revise");
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                planningSession.getPlanningSessionId(),
                planningSession.getActiveAttemptId(),
                "revise",
                "WAITING_FOR_USER",
                "추가 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(Map.of(
                        "questionId", "q_core_subject",
                        "slotKey", "core_subject",
                        "question", "홍보하실 자전거의 정확한 모델명과 핵심 기능 2가지를 알려주세요."
                )),
                Map.of(),
                Map.of("planning_surface", Map.of("mode", "revise")),
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt2 질문 수집",
                false,
                "temporal_planning",
                "추가로 확인할 질문이 있습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        ))
                .willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(briefVersionRepository.save(any(BriefVersion.class)))
                .willAnswer(invocation -> invocation.getArgument(0));
        given(briefViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request);

        ArgumentCaptor<PlanningMessage> messageCaptor = ArgumentCaptor.forClass(PlanningMessage.class);
        verify(planningMessageRepository).save(messageCaptor.capture());

        Map<String, Object> payload = messageCaptor.getValue().getPayload();
        assertThat(payload)
                .containsEntry("event_type", "pt2_question")
                .containsEntry("planning_mode", "revise")
                .containsEntry("question_scope", "single")
                .containsEntry("question_count", 1)
                .containsEntry("question_id", "q_core_subject");
    }

    @Test
    @DisplayName("finalize planning 결과는 사용자 승인 없이 내부 승인되어 generation 단계로 전환되어야 한다")
    void upsertPlanningResult_shouldAutoApproveFinalBriefForMvpFlow() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "finalize");
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                planningSession.getPlanningSessionId(),
                planningSession.getActiveAttemptId(),
                "finalize",
                "READY_FOR_APPROVAL",
                "최종 기획안이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of("planning_surface", Map.of("ready_to_finalize", true)),
                "최종 기획안",
                Map.of("target_audience", "바쁜 직장인"),
                Map.of("script_blueprint", Map.of("cta", "구매페이지")),
                Map.of(),
                "바쁜 직장인 대상 상품홍보 기획안",
                true,
                "temporal_planning",
                "최종 기획안이 준비되었습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        ))
                .willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(briefVersionRepository.save(any(BriefVersion.class)))
                .willAnswer(invocation -> invocation.getArgument(0));
        given(briefVersionRepository.findByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(List.of());
        given(briefViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request);

        ArgumentCaptor<BriefVersion> briefCaptor = ArgumentCaptor.forClass(BriefVersion.class);
        verify(briefVersionRepository, times(2)).save(briefCaptor.capture());
        BriefVersion approvedBrief = briefCaptor.getAllValues().get(1);

        assertThat(approvedBrief.getStatus()).isEqualTo(BriefStatus.APPROVED);
        assertThat(approvedBrief.getApprovedBy()).isEqualTo(userId);
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.BRIEF_APPROVED);
        assertThat(project.getCurrentStep()).isEqualTo(ProjectCurrentStep.GENERATION);
        assertThat(project.getActiveBriefVersionId()).isEqualTo(approvedBrief.getBriefVersionId());
        assertThat(planningSession.getStatus()).isEqualTo(com.java.bukae.project.entity.PlanningStatus.APPROVED);
        verify(projectEventRepository, times(2)).save(any());
    }

    @Test
    @DisplayName("동일 planning result 재전송은 중복 저장 없이 no-op 처리해야 한다")
    void upsertPlanningResult_shouldIgnoreDuplicatePayloadForSameSession() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "pt1_fast");
        List<Map<String, Object>> questions = List.of(Map.of(
                "questionId", "q_core_subject",
                "slotKey", "core_subject",
                "question", "홍보할 자전거의 구체적인 모델명과 핵심 특징을 알려주세요."
        ));
        Map<String, Object> artifacts = Map.of("planning_surface", Map.of("mode", "pt1_fast"));
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                planningSession.getPlanningSessionId(),
                planningSession.getActiveAttemptId(),
                "pt1_fast",
                "WAITING_FOR_USER",
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                questions,
                Map.of(),
                artifacts,
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt1 질문 수집",
                false,
                "temporal_planning",
                "상품홍보 기획에 필요한 핵심 질문을 준비했습니다."
        );
        com.java.bukae.project.entity.PlanningView planningView =
                com.java.bukae.project.entity.PlanningView.create(
                        project.getProjectId(),
                        planningSession.getPlanningSessionId()
                );
        planningView.update(
                planningSession.getPlanningSessionId(),
                com.java.bukae.project.entity.PlanningStatus.WAITING_FOR_USER,
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                questions,
                Map.of(),
                artifacts
        );
        BriefVersion briefVersion = BriefVersion.create(
                project.getProjectId(),
                planningSession.getPlanningSessionId(),
                1,
                BriefStatus.DRAFT,
                "temporal_planning",
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt1 질문 수집"
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        )).willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.of(planningView));
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(briefVersion));

        PlanningResultPersistenceResponse response =
                projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request);

        assertThat(response.applied()).isFalse();
        assertThat(response.ignored()).isTrue();
        assertThat(response.ignoreReason()).isEqualTo("DUPLICATE_RESULT");
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());

        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(planningViewRepository, never()).save(any());
        verify(briefVersionRepository, never()).save(any(BriefVersion.class));
        verify(briefViewRepository, never()).save(any());
        verify(projectRepository, never()).save(any(Project.class));
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("planning result 콜백의 planningSessionId가 프로젝트에 속하지 않으면 저장을 차단해야 한다")
    void upsertPlanningResult_shouldRejectForeignPlanningSession() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        UUID foreignSessionId = UUID.randomUUID();
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                foreignSessionId,
                "pt1_fast",
                "WAITING_FOR_USER",
                "기획 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                "Planning Brief",
                Map.of(),
                Map.of(),
                Map.of(),
                "pt1 질문 수집",
                false,
                "temporal_planning",
                "기획 질문이 준비되었습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(foreignSessionId, project.getProjectId()))
                .willReturn(Optional.empty());

        assertThatThrownBy(() -> projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request))
                .isInstanceOf(com.java.bukae.exception.BusinessException.class)
                .hasMessageContaining("planning session이 프로젝트에 속하지 않습니다");

        verifyNoInteractions(planningMessageRepository);
        verifyNoInteractions(planningViewRepository);
        verifyNoInteractions(briefVersionRepository);
        verifyNoInteractions(projectEventRepository);
    }

    @Test
    @DisplayName("내부 승인까지 끝난 finalize planning result 재전송은 승인 이벤트를 다시 만들지 않아야 한다")
    void upsertPlanningResult_shouldIgnoreDuplicateFinalizeApprovedReplay() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "finalize");
        BriefVersion approvedBrief = BriefVersion.create(
                project.getProjectId(),
                planningSession.getPlanningSessionId(),
                1,
                BriefStatus.REVIEW_READY,
                "temporal_planning",
                "최종 기획안",
                Map.of("target_audience", "바쁜 직장인"),
                Map.of("script_blueprint", Map.of("cta", "구매페이지")),
                Map.of(),
                "바쁜 직장인 대상 상품홍보 기획안"
        );
        approvedBrief.markApproved(userId);
        project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        project.updateActiveBriefVersion(approvedBrief.getBriefVersionId());
        Map<String, Object> artifacts = Map.of("planning_surface", Map.of("ready_to_finalize", true));
        PlanningView planningView = PlanningView.create(project.getProjectId(), planningSession.getPlanningSessionId());
        planningView.update(
                planningSession.getPlanningSessionId(),
                PlanningStatus.READY_FOR_APPROVAL,
                "최종 기획안이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                artifacts
        );
        PlanningResultUpsertRequest request = new PlanningResultUpsertRequest(
                planningSession.getPlanningSessionId(),
                planningSession.getActiveAttemptId(),
                "finalize",
                "READY_FOR_APPROVAL",
                "최종 기획안이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                artifacts,
                "최종 기획안",
                Map.of("target_audience", "바쁜 직장인"),
                Map.of("script_blueprint", Map.of("cta", "구매페이지")),
                Map.of(),
                "바쁜 직장인 대상 상품홍보 기획안",
                true,
                "temporal_planning",
                "최종 기획안이 준비되었습니다."
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        )).willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.of(planningView));
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(approvedBrief));

        projectRuntimeInternalService.upsertPlanningResult(project.getProjectId(), request);

        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(planningViewRepository, never()).save(any());
        verify(briefVersionRepository, never()).save(any(BriefVersion.class));
        verify(briefViewRepository, never()).save(any());
        verify(projectRepository, never()).save(any(Project.class));
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("동일 planning failure record 재전송은 실패 이벤트를 다시 만들지 않아야 한다")
    void recordProjectFailure_shouldIgnoreDuplicatePlanningFailure() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "자전거 홍보");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "revise");
        LocalDateTime occurredAt = LocalDateTime.parse("2026-05-14T12:00:00");
        project.markFailed("planning_pt1_failed", "PT1 질문 생성 중 오류가 발생했습니다.");
        PlanningView planningView = PlanningView.create(project.getProjectId(), planningSession.getPlanningSessionId());
        planningView.updateFailure(
                planningSession.getPlanningSessionId(),
                PlanningStatus.FAILED,
                "PT1 질문 생성 중 오류가 발생했습니다.",
                "planning_pt1_failed",
                "PT1 질문 생성 중 오류가 발생했습니다.",
                false,
                "잠시 후 다시 시도해 주세요.",
                "planning",
                occurredAt
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        )).willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.of(planningView));

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitIntake",
                        "handle_intake_submission",
                        "planning",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        false,
                        "잠시 후 다시 시도해 주세요.",
                        "planning",
                        "2026-05-14T12:00:00",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        planningSession.getPlanningSessionId(),
                        null
                )
        );

        verify(projectRepository, never()).save(any(Project.class));
        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningViewRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("admission 없는 planning failure callback은 receipt와 실패 상태를 저장하지 않아야 한다")
    void recordProjectFailure_shouldRejectMissingAdmissionBeforeMutation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "missing failure admission 프로젝트");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(project.getProjectId(), "pt1_fast");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                session.getPlanningSessionId(), project.getProjectId())).willReturn(Optional.of(session));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        org.mockito.Mockito.doThrow(new BusinessException(ErrorCode.PLAN_OPERATION_CONFLICT))
                .when(planAccessService).requireAdmitted(userId, session.getPlanningSessionId());

        assertThatThrownBy(() -> projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitIntake",
                        "handle_intake_submission",
                        "planning",
                        "planning_failed",
                        "기획에 실패했습니다.",
                        false,
                        "다시 시도해 주세요.",
                        "planning",
                        "2026-09-15T12:00:00",
                        "planning_failed",
                        "provider failed",
                        session.getPlanningSessionId(),
                        session.getActiveAttemptId(),
                        null
                )
        )).isInstanceOfSatisfying(BusinessException.class, exception ->
                assertThat(exception.getErrorCode()).isEqualTo(ErrorCode.PLAN_OPERATION_CONFLICT));

        verify(callbackReceiptRepository, never()).saveAndFlush(any());
        verify(projectRepository, never()).save(any(Project.class));
        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("active attempt가 있는 planning session은 attemptId 없는 callback을 무시해야 한다")
    void recordProjectFailure_shouldIgnoreMissingAttemptForActivePlanningSession() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "missing attempt planning failure 프로젝트");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "pt1_fast");
        PlanningView planningView = PlanningView.create(project.getProjectId(), planningSession.getPlanningSessionId());
        planningView.updateActiveAttempt(planningSession.getActiveAttemptId());

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        )).willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.of(planningView));

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitIntake",
                        "handle_intake_submission",
                        "planning",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        true,
                        "잠시 후 다시 시도해 주세요.",
                        "planning",
                        "2026-05-18T12:00:00",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        planningSession.getPlanningSessionId(),
                        null,
                        null
                )
        );

        verify(projectRepository, never()).save(any(Project.class));
        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningViewRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("stale planning failure callback은 현재 retry attempt 상태를 덮지 않아야 한다")
    void recordProjectFailure_shouldIgnoreStalePlanningAttemptFailure() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "stale planning failure 프로젝트");
        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "pt1_retry");
        UUID currentAttemptId = UUID.randomUUID();
        UUID staleAttemptId = UUID.randomUUID();
        planningSession.startAttempt(currentAttemptId, PlanningStatus.DRAFTING, "pt1_retry", "PT1 질문을 다시 생성 중입니다.");
        PlanningView planningView = PlanningView.create(project.getProjectId(), planningSession.getPlanningSessionId());
        planningView.updateActiveAttempt(currentAttemptId);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(planningSessionRepository.findByPlanningSessionIdAndProjectId(
                planningSession.getPlanningSessionId(),
                project.getProjectId()
        )).willReturn(Optional.of(planningSession));
        given(planningViewRepository.findById(project.getProjectId())).willReturn(Optional.of(planningView));

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitIntake",
                        "handle_intake_submission",
                        "planning",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        true,
                        "잠시 후 다시 시도해 주세요.",
                        "planning",
                        "2026-05-18T12:00:00",
                        "planning_pt1_failed",
                        "PT1 질문 생성 중 오류가 발생했습니다.",
                        planningSession.getPlanningSessionId(),
                        staleAttemptId,
                        null
                )
        );

        verify(projectRepository, never()).save(any(Project.class));
        verify(planningSessionRepository, never()).save(any(PlanningSession.class));
        verify(planningViewRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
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
        IntakeSubmission intakeSubmission = IntakeSubmission.create(
                project.getProjectId(),
                ContentCategory.SELF_NARRATIVE,
                1,
                Map.of("product_name", "테스트 상품"),
                Map.of(
                        "category", "SELF_NARRATIVE",
                        "frontendCategoryKey", "self-narrative",
                        "categoryVariant", "self_narrative",
                        "raw_input_summary", "상품 홍보 영상",
                        "required_fields_completed", false,
                        "missing_fields", List.of("one_line_intro", "proof_points"),
                        "input_quality", Map.of("completeness_score", 0.33),
                        "reference_usage_mode", "structure_transfer",
                        "reference_focus_point", "초반 훅 구조",
                        "fixed_inputs", Map.of(
                                "frontendCategoryKey", "self-narrative",
                                "categoryVariant", "self_narrative",
                                "core_material", "상품 홍보 영상",
                                "reference_usage_mode", "structure_transfer",
                                "reference_focus_point", "초반 훅 구조"
                        )
                )
        );
        ProductFactSheet factSheet = ProductFactSheet.create(
                project.getProjectId(),
                intakeSubmission.getIntakeSubmissionId(),
                ContentCategory.SELF_NARRATIVE,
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
        given(referenceTemplatePreparationRepository.findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                project.getProjectId(),
                benchmarkAnalysis.getBenchmarkAnalysisId(),
                List.of(ReferenceTemplatePreparationStatus.COMPLETED)
        )).willReturn(Optional.empty());

        PlanningExecutionContextResponse response = projectRuntimeInternalService.getPlanningExecutionContext(project.getProjectId());

        verify(planAccessService).admit(
                userId,
                PlanOperationType.PLANNING,
                planningSession.getPlanningSessionId(),
                PlanResourceType.PROJECT,
                project.getProjectId(),
                true
        );
        assertThat(response.planningSessionId()).isEqualTo(planningSession.getPlanningSessionId());
        assertThat(response.latestGenerationFeedback()).containsEntry("generation_mode", "explore");
        assertThat(response.latestGenerationFeedback()).containsKey("generation_quality_review");
        assertThat(response.latestGenerationFeedback()).containsKey("variant_scorecard");
        assertThat(response.latestGenerationFeedback()).containsEntry("comparison_summary", "대표안은 근거 선행형입니다.");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("script_payload")).get("scene_count")).isEqualTo(3);
        assertThat(response.intakeContext()).containsEntry("required_fields_completed", false);
        assertThat(response.intakeContext()).containsEntry("frontendCategoryKey", "self-narrative");
        assertThat(response.intakeContext()).containsEntry("categoryVariant", "self_narrative");
        assertThat(response.intakeContext()).containsEntry("reference_usage_mode", "structure_transfer");
        assertThat(response.intakeContext()).containsEntry("reference_focus_point", "초반 훅 구조");
        assertThat(((Map<?, ?>) response.intakeContext().get("fixed_inputs")).get("categoryVariant"))
                .isEqualTo("self_narrative");
        assertThat(((Map<?, ?>) response.intakeContext().get("fixed_inputs")).get("reference_usage_mode"))
                .isEqualTo("structure_transfer");
        assertThat((List<String>) response.intakeContext().get("missing_fields")).contains("one_line_intro", "proof_points");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("selected_variant_summary")).get("focus"))
                .isEqualTo("proof-forward");
        assertThat(((Map<?, ?>) response.latestGenerationFeedback().get("generation_quality_review")).get("verdict"))
                .isEqualTo("CTA가 약하고 proof가 너무 늦습니다.");
    }

    @Test
    @DisplayName("planning execution context는 reference template 준비 결과를 AI context 최상위에 포함해야 한다")
    void getPlanningExecutionContext_shouldIncludeReferenceTemplateContext() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "템플릿 프로젝트");
        UUID preparationId = UUID.randomUUID();
        BenchmarkAnalysis benchmarkAnalysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .analysisVersion("temporal.benchmark.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(ContentCategory.PRODUCT_PROMOTION)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .analysisRawPayload(Map.of())
                .build();
        IntakeSubmission intakeSubmission = IntakeSubmission.create(
                project.getProjectId(),
                ContentCategory.PRODUCT_PROMOTION,
                1,
                Map.of(),
                Map.of(
                        "selectedCreationMode", "reference_template",
                        "selected_creation_mode", "reference_template",
                        "referenceTemplatePayload", Map.of("slotValues", Map.of("slot-a", "권고사직")),
                        "fixed_inputs", Map.of("selected_creation_mode", "reference_template"),
                        "required_fields_completed", true,
                        "missing_fields", List.of()
                )
        );
        ProductFactSheet factSheet = ProductFactSheet.create(
                project.getProjectId(),
                intakeSubmission.getIntakeSubmissionId(),
                ContentCategory.PRODUCT_PROMOTION,
                Map.of("product_name", "템플릿 상품")
        );
        PlanningSession planningSession = PlanningSession.create(project.getProjectId(), "reference_template");
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.builder()
                .preparationId(preparationId)
                .projectId(project.getProjectId())
                .benchmarkAnalysisId(benchmarkAnalysis.getBenchmarkAnalysisId())
                .status(ReferenceTemplatePreparationStatus.COMPLETED)
                .requestPayload(Map.of())
                .resultPayload(Map.of(
                        "displayFramework", Map.of("summary", "씬 흐름"),
                        "slots", List.of(Map.of("slotId", "slot-a", "label", "핵심 상황"))
                ))
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                project.getProjectId(),
                BenchmarkAnalysisStatus.COMPLETED
        )).willReturn(Optional.of(benchmarkAnalysis));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.of(intakeSubmission));
        given(productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(factSheet));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.of(planningSession));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(planningSession.getPlanningSessionId()))
                .willReturn(List.of());
        given(briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(project.getProjectId()))
                .willReturn(Optional.empty());
        given(referenceTemplatePreparationRepository.findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                project.getProjectId(),
                benchmarkAnalysis.getBenchmarkAnalysisId(),
                List.of(ReferenceTemplatePreparationStatus.COMPLETED)
        )).willReturn(Optional.of(preparation));

        PlanningExecutionContextResponse response = projectRuntimeInternalService.getPlanningExecutionContext(project.getProjectId());

        verify(planAccessService).admit(
                userId,
                PlanOperationType.PLANNING,
                planningSession.getPlanningSessionId(),
                PlanResourceType.PROJECT,
                project.getProjectId(),
                true
        );
        assertThat(response.selectedCreationMode()).isEqualTo("reference_template");
        assertThat(response.intakeContext()).containsEntry("selected_creation_mode", "reference_template");
        assertThat(response.referenceTemplatePreparationId()).isEqualTo(preparationId);
        assertThat(response.referenceTemplatePreparation()).containsKey("displayFramework");
        assertThat(response.referenceTemplatePayload()).containsKey("slotValues");
    }

    @Test
    @DisplayName("generation 완료 저장은 scriptContent가 비어도 guide payload의 markdown으로 script.md를 복구해야 한다")
    void completeGeneration_shouldRecoverScriptArtifactFromGuidePayloadWhenScriptContentMissing() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "로봇청소기 홍보");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(com.java.bukae.project.entity.GenerationStatus.PREPARING);
        String fallbackScript = "| 타임라인 | 화면/피사체 | 자막 | 나레이션 | 감독 지시 |\n"
                + "| :--- | :--- | :--- | :--- | :--- |";

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(
                        Map.of(
                                "filming_guide", Map.of("title", "로봇청소기 촬영 가이드"),
                                "script_payload", Map.of("markdown_table", fallbackScript)
                        ),
                        ""
                )
        );

        ArgumentCaptor<GeneratedArtifact> artifactCaptor = ArgumentCaptor.forClass(GeneratedArtifact.class);
        verify(generatedArtifactRepository, times(2)).save(artifactCaptor.capture());
        verify(planAccessService).complete(userId, generationRequest.getGenerationRequestId());
        verify(planAccessService).complete(userId, project.getProjectId());
        verify(projectRetentionSnapshotService).captureOnProjectCompletion(project, generationRequest);

        GeneratedArtifact scriptArtifact = artifactCaptor.getAllValues().stream()
                .filter(artifact -> artifact.getArtifactType() == GeneratedArtifactType.SCRIPT_MD)
                .findFirst()
                .orElseThrow();
        assertThat(scriptArtifact.getMetadata()).containsEntry("content", fallbackScript);
        assertThat(generationRequest.getStatus()).isEqualTo(com.java.bukae.project.entity.GenerationStatus.COMPLETED);
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.COMPLETED);
        assertThat(project.getCurrentStep()).isEqualTo(ProjectCurrentStep.RESULT);
    }

    @Test
    @DisplayName("만료 프로젝트의 late generation callback은 terminal no-op이고 plan/receipt/artifact를 만들지 않아야 한다")
    void completeGeneration_shouldFenceLateCallbackBeforeAnyMutation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "만료 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1,
                "mvp.prompt.v1", "template.route.v1"
        );
        generationRequest.updateStatus(GenerationStatus.PREPARING);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        org.mockito.Mockito.lenient().when(projectRetentionGuard.allowRuntimeWrite(any(Project.class))).thenReturn(false);

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(Map.of("filming_guide", Map.of("title", "late")), "script")
        );

        verifyNoInteractions(planAccessService);
        verify(callbackReceiptRepository, never()).saveAndFlush(any());
        verify(generatedArtifactRepository, never()).save(any(GeneratedArtifact.class));
        verify(projectRetentionSnapshotService, never()).captureOnProjectCompletion(any(), any());
        verify(projectRepository, never()).save(any(Project.class));
    }

    @Test
    @DisplayName("실패 정산된 generation의 late success는 결과 저장과 commit을 수행하지 않아야 한다")
    void completeGeneration_shouldRejectLateSuccessAfterFailureRelease() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "실패 정산 generation");
        project.updateStatus(ProjectStatus.FAILED, ProjectCurrentStep.GENERATION);
        GenerationRequest request = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1, "v1", "route");
        request.markFailed("worker_failed", "이미 반환됨");

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(), request.getGenerationRequestId(),
                new GenerationCompleteRequest(Map.of("filming_guide", Map.of("title", "late")), "late"));

        verifyNoInteractions(planAccessService);
        verify(generatedArtifactRepository, never()).save(any(GeneratedArtifact.class));
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(request.getStatus()).isEqualTo(GenerationStatus.FAILED);
    }

    @Test
    @DisplayName("generation 완료 저장은 scene reference_captures를 guide json에 그대로 보존해야 한다")
    void completeGeneration_shouldPreserveSceneReferenceCapturesInGuideJson() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "레퍼런스 캡쳐 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(com.java.bukae.project.entity.GenerationStatus.PREPARING);
        Map<String, Object> guideContent = linkedMap(
                "filming_guide", linkedMap(
                        "title", "캡쳐 포함 촬영 가이드",
                        "scenes", List.of(linkedMap(
                                "scene_no", 1,
                                "title", "첫 장면",
                                "start_time_sec", 0,
                                "end_time_sec", 3,
                                "reference_captures", List.of(linkedMap(
                                        "image_path", "projects/project-1/generations/generation-1/reference-captures/scene-001-01.webp",
                                        "image_url", "https://storage.test/scene-001-01.webp",
                                        "timestamp_sec", 1.2,
                                        "label", "00:01"
                                ))
                        ))
                ),
                "script_payload", linkedMap("markdown_table", "| 타임라인 | 화면/피사체 |")
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(guideContent, "script")
        );

        ArgumentCaptor<GeneratedArtifact> artifactCaptor = ArgumentCaptor.forClass(GeneratedArtifact.class);
        verify(generatedArtifactRepository, times(2)).save(artifactCaptor.capture());
        GeneratedArtifact guideArtifact = artifactCaptor.getAllValues().stream()
                .filter(artifact -> artifact.getArtifactType() == GeneratedArtifactType.GUIDE_JSON)
                .findFirst()
                .orElseThrow();
        Map<?, ?> savedContent = (Map<?, ?>) guideArtifact.getMetadata().get("content");
        Map<?, ?> savedFilmingGuide = (Map<?, ?>) savedContent.get("filming_guide");
        List<?> savedScenes = (List<?>) savedFilmingGuide.get("scenes");
        Map<?, ?> firstScene = (Map<?, ?>) savedScenes.getFirst();
        List<?> captures = (List<?>) firstScene.get("reference_captures");
        Map<?, ?> firstCapture = (Map<?, ?>) captures.getFirst();

        assertThat(firstCapture.get("image_path")).isEqualTo("projects/project-1/generations/generation-1/reference-captures/scene-001-01.webp");
        assertThat(firstCapture.get("image_url")).isEqualTo("https://storage.test/scene-001-01.webp");
        assertThat(firstCapture.get("timestamp_sec")).isEqualTo(1.2);
        assertThat(firstCapture.get("label")).isEqualTo("00:01");
    }

    @Test
    @DisplayName("generation 완료 콜백 재전송은 artifact와 완료 이벤트를 다시 저장하지 않아야 한다")
    void completeGeneration_shouldIgnoreDuplicateCompletionReplay() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "중복 generation 완료 프로젝트");
        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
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
                "/guide.json",
                "guide-checksum",
                Map.of("content", Map.of("guide", "content"))
        );
        GeneratedArtifact scriptArtifact = GeneratedArtifact.create(
                generationRequest.getGenerationRequestId(),
                project.getProjectId(),
                GeneratedArtifactType.SCRIPT_MD,
                1,
                "script.md",
                "/script.md",
                "script-checksum",
                Map.of("content", "script")
        );
        GenerationView generationView = GenerationView.create(project.getProjectId());
        generationView.update(
                generationRequest.getGenerationRequestId(),
                com.java.bukae.project.entity.GenerationStatus.COMPLETED,
                guideArtifact.getPublicUrl(),
                scriptArtifact.getPublicUrl(),
                List.of(Map.of("artifactType", "GUIDE_JSON"), Map.of("artifactType", "SCRIPT_MD")),
                null
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.of(generationView));
        given(generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                generationRequest.getGenerationRequestId(),
                project.getProjectId(),
                GeneratedArtifactType.GUIDE_JSON
        )).willReturn(Optional.of(guideArtifact));
        given(generatedArtifactRepository.findByGenerationRequestIdAndProjectIdAndArtifactType(
                generationRequest.getGenerationRequestId(),
                project.getProjectId(),
                GeneratedArtifactType.SCRIPT_MD
        )).willReturn(Optional.of(scriptArtifact));

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(Map.of("filming_guide", Map.of("title", "가이드")), "script")
        );

        verify(generatedArtifactRepository, never()).save(any());
        verify(generationRequestRepository, never()).save(any());
        verify(generationViewRepository, never()).save(any());
        verify(projectRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("benchmark progress 업데이트는 submission progress_detail에 저장되어야 한다")
    void updateBenchmarkProgress_shouldPersistSubmissionProgressDetail() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "벤치마크 진행상태 프로젝트");
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        Map<String, Object> progress = Map.of(
                "stage", "analysis_running",
                "stageLabel", "벤치마크 영상을 분석하고 있습니다.",
                "stageIndex", 2,
                "stageTotal", 14,
                "percent", 10
        );

        given(benchmarkSubmissionRepository.findByBenchmarkSubmissionIdAndProjectId(
                submission.getBenchmarkSubmissionId(),
                project.getProjectId()
        )).willReturn(Optional.of(submission));

        projectRuntimeInternalService.updateBenchmarkProgress(
                project.getProjectId(),
                submission.getBenchmarkSubmissionId(),
                progress
        );

        ArgumentCaptor<BenchmarkSubmission> captor = ArgumentCaptor.forClass(BenchmarkSubmission.class);
        verify(benchmarkSubmissionRepository).save(captor.capture());
        Map<String, Object> savedProgress = captor.getValue().getProgressDetail();
        assertThat(savedProgress).containsEntry("stage", "analysis_running");
        assertThat(savedProgress).containsEntry("percent", 10);
        assertThat(savedProgress).containsKey("updatedAt");
    }

    @Test
    @DisplayName("benchmark progress 업데이트는 기존 percent보다 작은 값으로 되돌아가지 않아야 한다")
    void updateBenchmarkProgress_shouldKeepProgressPercentMonotonic() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "벤치마크 진행률 역행 방지 프로젝트");
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        submission.updateProgress(Map.of(
                "stage", "transcript_parallel_extracted",
                "stageLabel", "화면 자막과 나레이션 분리를 완료했습니다.",
                "stageIndex", 6,
                "stageTotal", 16,
                "percent", 58
        ));
        Map<String, Object> regressedProgress = Map.of(
                "stage", "gemini_token_count",
                "stageLabel", "영상 분석 입력 규모를 확인하고 있습니다.",
                "stageIndex", 9,
                "stageTotal", 16,
                "percent", 45
        );

        given(benchmarkSubmissionRepository.findByBenchmarkSubmissionIdAndProjectId(
                submission.getBenchmarkSubmissionId(),
                project.getProjectId()
        )).willReturn(Optional.of(submission));

        projectRuntimeInternalService.updateBenchmarkProgress(
                project.getProjectId(),
                submission.getBenchmarkSubmissionId(),
                regressedProgress
        );

        ArgumentCaptor<BenchmarkSubmission> captor = ArgumentCaptor.forClass(BenchmarkSubmission.class);
        verify(benchmarkSubmissionRepository).save(captor.capture());
        Map<String, Object> savedProgress = captor.getValue().getProgressDetail();
        assertThat(savedProgress).containsEntry("stage", "gemini_token_count");
        assertThat(savedProgress).containsEntry("percent", 58);
        assertThat(savedProgress).containsKey("updatedAt");
    }

    @Test
    @DisplayName("benchmark 완료 콜백은 50자를 초과하는 edit pace 설명을 자르지 않고 저장해야 한다")
    void completeBenchmarkAnalysis_shouldPreserveLongEditPaceDescription() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "긴 edit pace 프로젝트");
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        String editPace = "빠른 도입 뒤 장면 전환 속도를 점진적으로 늦추고 핵심 설명 구간에서는 충분한 호흡을 확보하는 편집 리듬";

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findById(submission.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(benchmarkAnalysisViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(benchmarkAnalysisRepository.save(any(BenchmarkAnalysis.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        projectRuntimeInternalService.completeBenchmarkAnalysis(
                project.getProjectId(),
                new BenchmarkAnalysisCompleteRequest(
                        submission.getBenchmarkSubmissionId(),
                        "temporal.benchmark.v3",
                        "PRODUCT_PROMOTION",
                        "hook",
                        editPace,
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

        ArgumentCaptor<BenchmarkAnalysis> captor = ArgumentCaptor.forClass(BenchmarkAnalysis.class);
        verify(benchmarkAnalysisRepository).save(captor.capture());
        verify(planAccessService).requireAdmitted(userId, project.getProjectId());
        assertThat(captor.getValue().getEditPace()).isEqualTo(editPace);
    }

    @Test
    @DisplayName("benchmark 완료 콜백은 transcript unit trace를 별도 저장하고 raw payload에서는 디버그 덩어리를 제거해야 한다")
    void completeBenchmarkAnalysis_shouldPersistTranscriptUnitTraceSeparately() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "벤치마크 trace 프로젝트");
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        Map<String, Object> tracePayload = Map.of(
                "version", "benchmark_transcript_unit_trace.v1",
                "route", "mixed_narration_subtitle",
                "primary_field", "spoken",
                "raw_units", Map.of("spoken", List.of(Map.of("unit_id", "s_001", "text", "첫 문장"))),
                "sentence_units", Map.of("spoken", List.of(Map.of("sentence_id", "ss_001", "text", "첫 문장"))),
                "scene_assignments", List.of(Map.of(
                        "scene_number", 1,
                        "spoken_sentence_ids", List.of("ss_001")
                )),
                "unassigned_sentences", List.of(),
                "retry_inputs", List.of(Map.of("primary_field", "spoken")),
                "retry_outputs", List.of(Map.of("status", "applied"))
        );
        Map<String, Object> rawPayload = new LinkedHashMap<>();
        rawPayload.put("benchmark_scene_transcripts", Map.of("scenes", List.of()));
        Map<String, Object> scriptTracks = Map.of(
                "version", "benchmark_script_tracks.v1",
                "transcript_mode", "mixed_narration_subtitle",
                "fixed_overlays", List.of(),
                "narration_segments", List.of(Map.of(
                        "id", "narration_001",
                        "start_time_sec", 1.0,
                        "end_time_sec", 2.0,
                        "text", "원문 발화",
                        "source_unit_ids", List.of("s_001"),
                        "confidence", "HIGH"
                )),
                "screen_text_events", List.of()
        );
        rawPayload.put("benchmark_script_tracks", scriptTracks);
        rawPayload.put("benchmark_transcript_unit_trace", tracePayload);
        rawPayload.put("scene_script_resolution_debug", Map.of("last_llm_response", Map.of()));
        rawPayload.put("benchmark_subtitle_ocr_raw_payload", Map.of("chunks", List.of()));

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findById(submission.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(benchmarkAnalysisViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(benchmarkAnalysisRepository.save(any(BenchmarkAnalysis.class)))
                .willAnswer(invocation -> invocation.getArgument(0));
        given(benchmarkTranscriptUnitTraceRepository.save(any(BenchmarkTranscriptUnitTrace.class)))
                .willAnswer(invocation -> invocation.getArgument(0));

        projectRuntimeInternalService.completeBenchmarkAnalysis(
                project.getProjectId(),
                new BenchmarkAnalysisCompleteRequest(
                        submission.getBenchmarkSubmissionId(),
                        "temporal.benchmark.v3",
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
                        rawPayload
                )
        );

        ArgumentCaptor<BenchmarkAnalysis> analysisCaptor = ArgumentCaptor.forClass(BenchmarkAnalysis.class);
        verify(benchmarkAnalysisRepository).save(analysisCaptor.capture());
        assertThat(analysisCaptor.getValue().getAnalysisRawPayload())
                .containsKey("benchmark_scene_transcripts")
                .containsEntry("benchmark_script_tracks", scriptTracks)
                .doesNotContainKeys(
                        "benchmark_transcript_unit_trace",
                        "scene_script_resolution_debug",
                        "benchmark_subtitle_ocr_raw_payload"
                );

        ArgumentCaptor<BenchmarkTranscriptUnitTrace> traceCaptor =
                ArgumentCaptor.forClass(BenchmarkTranscriptUnitTrace.class);
        verify(benchmarkTranscriptUnitTraceRepository).save(traceCaptor.capture());
        BenchmarkTranscriptUnitTrace savedTrace = traceCaptor.getValue();
        assertThat(savedTrace.getBenchmarkAnalysisId()).isEqualTo(analysisCaptor.getValue().getBenchmarkAnalysisId());
        assertThat(savedTrace.getProjectId()).isEqualTo(project.getProjectId());
        assertThat(savedTrace.getBenchmarkSubmissionId()).isEqualTo(submission.getBenchmarkSubmissionId());
        assertThat(savedTrace.getTraceVersion()).isEqualTo("benchmark_transcript_unit_trace.v1");
        assertThat(savedTrace.getRoute()).isEqualTo("mixed_narration_subtitle");
        assertThat(savedTrace.getPrimaryField()).isEqualTo("spoken");
        assertThat(savedTrace.getRawUnits()).containsKey("spoken");
        assertThat(savedTrace.getSentenceUnits()).containsKey("spoken");
        assertThat(savedTrace.getSceneAssignments()).hasSize(1);
        assertThat(savedTrace.getUnassignedSentences()).isEmpty();
        assertThat(savedTrace.getRetryInputs()).hasSize(1);
        assertThat(savedTrace.getRetryOutputs()).hasSize(1);
    }

    @Test
    @DisplayName("benchmark 완료 콜백 재전송은 analysis와 완료 이벤트를 다시 저장하지 않아야 한다")
    void completeBenchmarkAnalysis_shouldIgnoreDuplicateCompletionReplay() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "중복 벤치마크 완료 프로젝트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        submission.updateStatus(BenchmarkSubmissionStatus.COMPLETED);
        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(project.getProjectId())
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion("temporal.benchmark.v1")
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .benchmarkProfile(Map.of())
                .benchmarkDna(Map.of())
                .riskReport(Map.of())
                .completedAt(LocalDateTime.now())
                .build();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findById(submission.getBenchmarkSubmissionId()))
                .willReturn(Optional.of(submission));
        given(benchmarkAnalysisRepository.findTopByProjectIdAndBenchmarkSubmissionIdAndStatusOrderByCompletedAtDesc(
                project.getProjectId(),
                submission.getBenchmarkSubmissionId(),
                BenchmarkAnalysisStatus.COMPLETED
        )).willReturn(Optional.of(analysis));

        projectRuntimeInternalService.completeBenchmarkAnalysis(
                project.getProjectId(),
                new BenchmarkAnalysisCompleteRequest(
                        submission.getBenchmarkSubmissionId(),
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

        verify(benchmarkAnalysisRepository, never()).save(any());
        verify(benchmarkAnalysisViewRepository, never()).save(any());
        verify(benchmarkSubmissionRepository, never()).save(any());
        verify(projectRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("benchmark 실패 기록은 submission 실패 상태와 progress_detail에 저장되어야 한다")
    void recordProjectFailure_shouldPersistBenchmarkFailureOnExactSubmission() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "벤치마크 실패 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                submission.getBenchmarkSubmissionId(), project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        ProjectFailureRecordResponse result = projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitBenchmark",
                        "handle_benchmark_submission",
                        "scene_summary",
                        "benchmark_quality_failed",
                        "분석 생성에 실패했습니다. 다시 시도해 주세요.",
                        false,
                        "다시 시도해 주세요.",
                        "benchmark",
                        "2026-04-30T10:15:30",
                        "benchmark_quality_failed",
                        "scene summary fallback",
                        null,
                        null,
                        null,
                        null,
                        submission.getBenchmarkSubmissionId()
                )
        );

        assertThat(result.status()).isEqualTo("APPLIED");
        assertThat(result.benchmarkSubmissionId()).isEqualTo(submission.getBenchmarkSubmissionId());
        assertThat(project.getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(submission.getStatus()).isEqualTo(BenchmarkSubmissionStatus.FAILED);
        assertThat(submission.getFailureCategory()).isEqualTo("benchmark_quality_failed");
        assertThat(submission.getFailureSummary()).isEqualTo("분석 생성에 실패했습니다. 다시 시도해 주세요.");
        assertThat(submission.getProgressDetail())
                .containsEntry("stage", "scene_summary")
                .containsEntry("stageLabel", "벤치마크 분석 중 오류가 발생했습니다.")
                .containsEntry("failureCategory", "benchmark_quality_failed")
                .containsEntry("userMessage", "분석 생성에 실패했습니다. 다시 시도해 주세요.");

        verify(projectRepository).save(project);
        verify(benchmarkSubmissionRepository).save(submission);
        verify(planAccessService).fail(userId, project.getProjectId());
        ArgumentCaptor<ProjectEvent> eventCaptor = ArgumentCaptor.forClass(ProjectEvent.class);
        verify(projectEventRepository).save(eventCaptor.capture());
        assertThat(eventCaptor.getValue().getEventType()).isEqualTo(ProjectEventType.BENCHMARK_ANALYSIS_FAILED);
    }

    @Test
    @DisplayName("failure callback은 offset timestamp를 wall-clock LocalDateTime으로 정규화하고 machine field 길이를 제한해야 한다")
    void recordProjectFailure_shouldNormalizeOffsetAndBoundMachineFields() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "bounded failure 프로젝트");
        String oversized = "x".repeat(240);

        stubBenchmarkSubmission(project);
        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        oversized,
                        oversized,
                        oversized,
                        oversized,
                        "자연어 실패 설명",
                        true,
                        "다시 시도해 주세요.",
                        oversized,
                        "2026-05-18T22:28:57.113+09:00",
                        oversized,
                        "긴 오류 메시지",
                        null,
                        null,
                        null,
                        null
                )
        );

        assertThat(project.getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(project.getLastErrorCode()).hasSize(100);
        ArgumentCaptor<ProjectView> viewCaptor = ArgumentCaptor.forClass(ProjectView.class);
        verify(projectViewRepository).save(viewCaptor.capture());
        assertThat(viewCaptor.getValue().getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(viewCaptor.getValue().getLastFailureCategory()).hasSize(100);
        assertThat(viewCaptor.getValue().getLastFailureSource()).hasSize(100);
        assertThat(viewCaptor.getValue().getLastFailureOccurredAt())
                .isEqualTo(LocalDateTime.parse("2026-05-18T22:28:57.113"));
    }

    @Test
    @DisplayName("project public failure response는 raw worker error 대신 safe summary만 노출해야 한다")
    void recordProjectFailure_shouldKeepRawWorkerErrorOutOfPublicProjectResponse() throws Exception {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "safe failure response 프로젝트");
        String failureSummary = "분석 생성에 실패했습니다. 다시 시도해 주세요.";
        String rawWorkerError = "{\"stack\":\"java.lang.IllegalStateException: provider secret=top-secret\",\"debug\":true}";

        stubBenchmarkSubmission(project);
        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitBenchmark",
                        "handle_benchmark_submission",
                        "scene_summary",
                        "benchmark_quality_failed",
                        failureSummary,
                        false,
                        "다시 시도해 주세요.",
                        "benchmark",
                        "2026-05-18T22:28:57.113+09:00",
                        "benchmark_quality_failed",
                        rawWorkerError,
                        null,
                        null
                )
        );

        ArgumentCaptor<ProjectView> viewCaptor = ArgumentCaptor.forClass(ProjectView.class);
        verify(projectViewRepository).save(viewCaptor.capture());
        ProjectView savedView = viewCaptor.getValue();
        ProjectDetailResponse response = new ProjectResponseAssembler(generationViewRepository)
                .toProjectDetail(project, savedView);
        String publicJson = new ObjectMapper().findAndRegisterModules().writeValueAsString(response);

        assertThat(project.getLastErrorMessage()).isEqualTo(failureSummary);
        assertThat(response.lastErrorMessage()).isEqualTo(failureSummary);
        assertThat(response.failure().message()).isEqualTo(failureSummary);
        assertThat(publicJson).contains(failureSummary).doesNotContain(rawWorkerError);
    }

    @Test
    @DisplayName("bounded machine field는 emoji code point 기준으로 안전하게 절단해야 한다")
    void boundedMachineField_shouldHandleSurrogatePairsByCodePoint() {
        String emoji = "\uD83D\uDE00";
        String fiftyOneEmoji = emoji.repeat(51);
        String oneHundredOneEmoji = emoji.repeat(101);

        Project firstProject = Project.create(UUID.randomUUID(), "51 emoji failure 프로젝트");
        stubBenchmarkSubmission(firstProject);
        given(projectRepository.findById(firstProject.getProjectId())).willReturn(Optional.of(firstProject));
        given(projectViewRepository.findById(firstProject.getProjectId())).willReturn(Optional.empty());
        projectRuntimeInternalService.recordProjectFailure(
                firstProject.getProjectId(),
                benchmarkFailureRequest(fiftyOneEmoji, fiftyOneEmoji)
        );

        Project secondProject = Project.create(UUID.randomUUID(), "101 emoji failure 프로젝트");
        stubBenchmarkSubmission(secondProject);
        given(projectRepository.findById(secondProject.getProjectId())).willReturn(Optional.of(secondProject));
        given(projectViewRepository.findById(secondProject.getProjectId())).willReturn(Optional.empty());
        projectRuntimeInternalService.recordProjectFailure(
                secondProject.getProjectId(),
                benchmarkFailureRequest(oneHundredOneEmoji, oneHundredOneEmoji)
        );

        assertThat(firstProject.getLastErrorCode()).isEqualTo(fiftyOneEmoji);
        assertThat(firstProject.getLastErrorCode().codePointCount(0, firstProject.getLastErrorCode().length()))
                .isEqualTo(51);
        assertThat(secondProject.getLastErrorCode().codePointCount(0, secondProject.getLastErrorCode().length()))
                .isEqualTo(100);
        assertThat(secondProject.getLastErrorCode()).isEqualTo(emoji.repeat(100));
    }

    @Test
    @DisplayName("malformed occurredAt은 failure projection을 중단하지 않고 서버 시각으로 대체해야 한다")
    void recordProjectFailure_shouldFallbackMalformedOccurredAt() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "malformed occurredAt 프로젝트");
        stubBenchmarkSubmission(project);
        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                benchmarkFailureRequest("not-a-timestamp")
        );

        ArgumentCaptor<ProjectView> viewCaptor = ArgumentCaptor.forClass(ProjectView.class);
        verify(projectViewRepository).save(viewCaptor.capture());
        assertThat(viewCaptor.getValue().getLastFailureOccurredAt()).isNotNull();
    }

    @Test
    @DisplayName("benchmark submission id가 없고 후보가 없으면 fail-closed 해야 한다")
    void recordProjectFailure_shouldFailClosedWithoutUnambiguousSubmission() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "missing reservation failure 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        assertThatThrownBy(() -> projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(), benchmarkFailureRequest()))
                .isInstanceOf(IllegalArgumentException.class);

        assertThat(project.getStatus()).isEqualTo(ProjectStatus.BENCHMARK_ANALYZING);
        verify(projectEventRepository, never()).save(any(ProjectEvent.class));
        verify(planAccessService, never()).fail(any(), any());
    }

    @Test
    @DisplayName("benchmark 실패는 credit ledger 없이 project plan operation과 projection을 실패 처리해야 한다")
    void recordProjectFailure_shouldFailBenchmarkProjectOperation() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "benchmark missing reservation 프로젝트");
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findLatestByProjectIdForUpdate(project.getProjectId()))
                .willReturn(Optional.of(submission));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                benchmarkFailureRequest()
        );

        assertThat(project.getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(submission.getStatus()).isEqualTo(BenchmarkSubmissionStatus.FAILED);
        verify(benchmarkSubmissionRepository).save(submission);
        verify(projectEventRepository).save(any(ProjectEvent.class));
        verify(planAccessService).fail(userId, project.getProjectId());
    }

    @Test
    @DisplayName("generation 실패는 generation과 project plan operation을 함께 실패 처리해야 한다")
    void recordProjectFailure_shouldFailGenerationAndProjectOperations() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "generation missing reservation 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1, "prompt", "model");
        UUID generationRequestId = generationRequest.getGenerationRequestId();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequestId, project.getProjectId())).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "requestGeneration",
                        "handle_generation",
                        "GENERATION",
                        "generation_failed",
                        "생성에 실패했습니다.",
                        true,
                        "다시 시도해 주세요.",
                        "generation",
                        "2026-05-18T22:28:57.113+09:00",
                        "generation_failed",
                        "provider failed",
                        null,
                        null,
                        generationRequestId,
                        null
                )
        );

        assertThat(project.getStatus()).isEqualTo(ProjectStatus.FAILED);
        assertThat(generationRequest.getStatus()).isEqualTo(GenerationStatus.FAILED);
        verify(projectEventRepository).save(any(ProjectEvent.class));
        verify(planAccessService).fail(userId, generationRequestId);
        verify(planAccessService).fail(userId, project.getProjectId());
    }

    @Test
    @DisplayName("동일 failure callback은 receipt/event/plan terminal을 한 번만 처리해야 한다")
    void recordProjectFailure_shouldDeduplicateReceiptEventAndPlanTerminal() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "idempotent failure 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(), UUID.randomUUID(), "single", 1, "prompt", "model");
        UUID generationRequestId = generationRequest.getGenerationRequestId();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequestId, project.getProjectId())).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());
        given(callbackReceiptRepository.existsByIdempotencyKey(any())).willReturn(false, true);

        ProjectFailureRecordRequest request = new ProjectFailureRecordRequest(
                "requestGeneration",
                "handle_generation",
                "GENERATION",
                "generation_failed",
                "생성에 실패했습니다.",
                true,
                "다시 시도해 주세요.",
                "generation",
                "2026-05-18T22:28:57.113+09:00",
                "generation_failed",
                "provider failed",
                null,
                null,
                generationRequestId,
                null
        );

        projectRuntimeInternalService.recordProjectFailure(project.getProjectId(), request);
        projectRuntimeInternalService.recordProjectFailure(project.getProjectId(), request);

        verify(callbackReceiptRepository, times(1)).saveAndFlush(any());
        verify(projectEventRepository, times(1)).save(any(ProjectEvent.class));
        verify(planAccessService, times(1)).fail(userId, generationRequestId);
        verify(planAccessService, times(1)).fail(userId, project.getProjectId());
    }

    private ProjectFailureRecordRequest benchmarkFailureRequest() {
        return benchmarkFailureRequest("2026-05-18T22:28:57.113+09:00");
    }

    private BenchmarkSubmission stubBenchmarkSubmission(Project project) {
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        org.mockito.Mockito.lenient().when(benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(project.getProjectId()))
                .thenReturn(Optional.of(submission));
        org.mockito.Mockito.lenient().when(benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                submission.getBenchmarkSubmissionId(), project.getProjectId()))
                .thenReturn(Optional.of(submission));
        return submission;
    }

    private ProjectFailureRecordRequest benchmarkFailureRequest(String occurredAt) {
        return new ProjectFailureRecordRequest(
                "submitBenchmark",
                "handle_benchmark_submission",
                "scene_summary",
                "benchmark_quality_failed",
                "분석 생성에 실패했습니다.",
                false,
                "다시 시도해 주세요.",
                "benchmark",
                occurredAt,
                "benchmark_quality_failed",
                "scene summary failed",
                null,
                null,
                null,
                null
        );
    }

    private ProjectFailureRecordRequest benchmarkFailureRequest(String failureCategory, String errorCode) {
        return new ProjectFailureRecordRequest(
                "submitBenchmark",
                "handle_benchmark_submission",
                "scene_summary",
                failureCategory,
                "분석 생성에 실패했습니다.",
                false,
                "다시 시도해 주세요.",
                "benchmark",
                "2026-05-18T22:28:57.113+09:00",
                errorCode,
                "provider failed",
                null,
                null
        );
    }

    @Test
    @DisplayName("generation 실패 기록 재전송은 실패 이벤트를 다시 저장하지 않아야 한다")
    void recordProjectFailure_shouldIgnoreDuplicateGenerationFailure() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "중복 generation 실패 프로젝트");
        project.markFailed("generation_quality_failed", "생성에 실패했습니다. 다시 시도해 주세요.");
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.markFailed("generation_quality_failed", "script generation failed");
        LocalDateTime occurredAt = LocalDateTime.parse("2026-04-30T10:15:30");
        GenerationView generationView = GenerationView.create(project.getProjectId());
        generationView.updateFailure(
                generationRequest.getGenerationRequestId(),
                com.java.bukae.project.entity.GenerationStatus.FAILED,
                "generation_quality_failed",
                "생성에 실패했습니다. 다시 시도해 주세요.",
                false,
                "다시 시도해 주세요.",
                "generation",
                occurredAt,
                "script generation failed"
        );
        ProjectView projectView = ProjectView.from(project);
        projectView.updateFailure(
                "generation_quality_failed",
                "생성에 실패했습니다. 다시 시도해 주세요.",
                false,
                "다시 시도해 주세요.",
                "generation",
                occurredAt
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.of(generationView));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.of(projectView));

        ProjectFailureRecordResponse result = projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "requestGeneration",
                        "handle_generation",
                        "script_generation",
                        "generation_quality_failed",
                        "생성에 실패했습니다. 다시 시도해 주세요.",
                        false,
                        "다시 시도해 주세요.",
                        "generation",
                        "2026-04-30T10:15:30",
                        "generation_quality_failed",
                        "script generation failed",
                        null,
                        generationRequest.getGenerationRequestId()
                )
        );

        assertThat(result.status()).isEqualTo("NOOP_DUPLICATE");
        assertThat(result.benchmarkSubmissionId()).isNull();
        verify(projectRepository, never()).save(any());
        verify(generationRequestRepository, never()).save(any());
        verify(generationViewRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("generation failure 대상 request id가 프로젝트에 없으면 최신 request로 대체하지 않아야 한다")
    void recordProjectFailure_shouldRejectUnknownGenerationRequestId() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "stale generation failure 프로젝트");
        UUID staleGenerationRequestId = UUID.randomUUID();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                staleGenerationRequestId,
                project.getProjectId()
        )).willReturn(Optional.empty());

        assertThatThrownBy(() -> projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "requestGeneration",
                        "handle_generation",
                        "script_generation",
                        "generation_quality_failed",
                        "생성에 실패했습니다. 다시 시도해 주세요.",
                        false,
                        "다시 시도해 주세요.",
                        "generation",
                        "2026-04-30T10:15:30",
                        "generation_quality_failed",
                        "script generation failed",
                        null,
                        staleGenerationRequestId
                )
        )).hasMessageContaining("generation failure 대상 generation request를 찾을 수 없습니다.");

        verify(generationRequestRepository, never()).findTopByProjectIdOrderByCreatedAtDesc(any());
        verify(callbackReceiptRepository, never()).saveAndFlush(any());
        verify(projectRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("generation 완료 receipt key는 guideContent map 순서가 달라도 동일해야 한다")
    void completeGeneration_shouldUseCanonicalReceiptKeyForGuideContent() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "canonical generation 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest generationRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        generationRequest.updateStatus(com.java.bukae.project.entity.GenerationStatus.PREPARING);
        GenerationView generationView = GenerationView.create(project.getProjectId());
        generationView.update(
                generationRequest.getGenerationRequestId(),
                com.java.bukae.project.entity.GenerationStatus.PREPARING,
                null,
                null,
                List.of(),
                null
        );
        Map<String, Object> orderedGuide = linkedMap(
                "script_payload", linkedMap("tone", "calm", "hook", "before-after"),
                "filming_guide", linkedMap("shot", "closeup", "duration", 15)
        );
        Map<String, Object> reorderedGuide = linkedMap(
                "filming_guide", linkedMap("duration", 15, "shot", "closeup"),
                "script_payload", linkedMap("hook", "before-after", "tone", "calm")
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                generationRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(generationRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.of(generationView));
        given(projectViewRepository.findById(project.getProjectId())).willReturn(Optional.empty());

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(orderedGuide, "script")
        );
        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                generationRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(reorderedGuide, "script")
        );

        ArgumentCaptor<com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt> receiptCaptor =
                ArgumentCaptor.forClass(com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt.class);
        verify(callbackReceiptRepository, times(2)).saveAndFlush(receiptCaptor.capture());
        assertThat(receiptCaptor.getAllValues())
                .extracting(com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt::getIdempotencyKey)
                .containsOnly(receiptCaptor.getAllValues().getFirst().getIdempotencyKey());
    }

    @Test
    @DisplayName("stale generation 완료 callback은 현재 generation request를 덮지 않아야 한다")
    void completeGeneration_shouldIgnoreStaleGenerationRequestCompletion() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "stale generation 프로젝트");
        project.updateStatus(ProjectStatus.GENERATION_IN_PROGRESS, ProjectCurrentStep.GENERATION);
        GenerationRequest staleRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        GenerationRequest activeRequest = GenerationRequest.create(
                project.getProjectId(),
                UUID.randomUUID(),
                "single",
                1,
                "mvp.prompt.v1",
                "template.route.v1"
        );
        GenerationView generationView = GenerationView.create(project.getProjectId());
        generationView.update(
                activeRequest.getGenerationRequestId(),
                com.java.bukae.project.entity.GenerationStatus.PREPARING,
                null,
                null,
                List.of(),
                null
        );

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(generationRequestRepository.findByGenerationRequestIdAndProjectId(
                staleRequest.getGenerationRequestId(),
                project.getProjectId()
        )).willReturn(Optional.of(staleRequest));
        given(generationViewRepository.findById(project.getProjectId())).willReturn(Optional.of(generationView));

        projectRuntimeInternalService.completeGeneration(
                project.getProjectId(),
                staleRequest.getGenerationRequestId(),
                new GenerationCompleteRequest(Map.of("guide", "old"), "old script")
        );

        verify(generatedArtifactRepository, never()).save(any());
        verify(generationRequestRepository, never()).save(any());
        verify(generationViewRepository, never()).save(any());
        verify(projectRepository, never()).save(any(Project.class));
        verify(projectEventRepository, never()).save(any());
    }

    @Test
    @DisplayName("benchmark 실패 기록 재전송은 실패 이벤트를 다시 저장하지 않아야 한다")
    void recordProjectFailure_shouldIgnoreDuplicateBenchmarkFailure() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "중복 benchmark 실패 프로젝트");
        project.markFailed("benchmark_quality_failed", "분석 생성에 실패했습니다. 다시 시도해 주세요.");
        BenchmarkSubmission submission = BenchmarkSubmission.create(
                project.getProjectId(),
                "https://example.com/video",
                "https://example.com/video",
                BenchmarkPlatformType.YOUTUBE
        );
        LocalDateTime occurredAt = LocalDateTime.parse("2026-04-30T10:15:30");
        submission.markFailed(
                "benchmark_quality_failed",
                "분석 생성에 실패했습니다. 다시 시도해 주세요.",
                Map.of("stage", "scene_summary", "updatedAt", occurredAt.toString())
        );
        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                submission.getBenchmarkSubmissionId(), project.getProjectId()))
                .willReturn(Optional.of(submission));
        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "submitBenchmark",
                        "handle_benchmark_submission",
                        "scene_summary",
                        "benchmark_quality_failed",
                        "분석 생성에 실패했습니다. 다시 시도해 주세요.",
                        false,
                        "다시 시도해 주세요.",
                        "benchmark",
                        "2026-04-30T10:15:30",
                        "benchmark_quality_failed",
                        "scene summary failed",
                        null,
                        null,
                        null,
                        null,
                        submission.getBenchmarkSubmissionId()
                )
        );

        verify(projectRepository, never()).save(any());
        verify(benchmarkSubmissionRepository, never()).save(any());
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository, never()).save(any());
    }

    private static Map<String, Object> linkedMap(Object... keyValues) {
        Map<String, Object> map = new LinkedHashMap<>();
        for (int i = 0; i < keyValues.length; i += 2) {
            map.put((String) keyValues[i], keyValues[i + 1]);
        }
        return map;
    }

    @Test
    @DisplayName("reference template preparation 실패는 프로젝트 전체가 아니라 준비 요청만 실패 처리한다")
    void recordProjectFailure_shouldMarkReferenceTemplatePreparationFailedOnly() {
        UUID userId = UUID.randomUUID();
        Project project = Project.create(userId, "reference template preparation failure 프로젝트");
        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        UUID benchmarkAnalysisId = UUID.randomUUID();
        ReferenceTemplatePreparation preparation = ReferenceTemplatePreparation.create(
                project.getProjectId(),
                benchmarkAnalysisId,
                Map.of("benchmarkAnalysisId", benchmarkAnalysisId.toString())
        );
        preparation.markPreparing();

        given(projectRepository.findById(project.getProjectId())).willReturn(Optional.of(project));
        given(referenceTemplatePreparationRepository.findByPreparationIdAndProjectId(
                preparation.getPreparationId(),
                project.getProjectId()
        )).willReturn(Optional.of(preparation));

        projectRuntimeInternalService.recordProjectFailure(
                project.getProjectId(),
                new ProjectFailureRecordRequest(
                        "requestReferenceTemplatePreparation",
                        "handle_reference_template_preparation",
                        "INTAKE_FORM",
                        "llm_structured_output_failed",
                        "AI 응답 구조를 검증하지 못했습니다.",
                        false,
                        "처음부터 다시 시도해 주세요.",
                        "reference_template_preparation",
                        "2026-05-29T10:00:00",
                        "llm_structured_output_failed",
                        "AI 응답 구조를 검증하지 못했습니다.",
                        null,
                        null,
                        null,
                        preparation.getPreparationId()
                )
        );

        assertThat(preparation.getStatus()).isEqualTo(ReferenceTemplatePreparationStatus.FAILED);
        assertThat(preparation.getLastErrorCode()).isEqualTo("llm_structured_output_failed");
        verify(referenceTemplatePreparationRepository).save(preparation);
        verify(planAccessService).fail(userId, preparation.getPreparationId());
        verify(projectRepository, never()).save(any(Project.class));
        verify(projectViewRepository, never()).save(any());
        verify(projectEventRepository).save(any(ProjectEvent.class));
        verifyNoInteractions(productEventRecorder);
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
        verifyNoInteractions(planAccessService);
    }
}
