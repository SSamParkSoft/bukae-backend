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
        projectRuntimeInternalService = new ProjectRuntimeInternalService(
                projectRepository,
                projectViewRepository,
                projectEventRepository,
                callbackReceiptRepository,
                benchmarkSubmissionRepository,
                planningSessionRepository,
                planningViewRepository,
                generationRequestRepository,
                generationViewRepository,
                referenceTemplatePreparationRepository,
                productEventRecorder,
                planAccessService,
                lifecycleFence,
                projectRetentionGuard
        );
    }

    @Test
    void legacyExecutionContextsAndSuccessCallbacksFailBeforeReadsOrWrites() {
        for (var method : ProjectRuntimeInternalService.class.getDeclaredMethods()) {
            if (!java.util.Set.of("getBenchmarkExecutionContext", "completeBenchmarkAnalysis", "getPlanningExecutionContext",
                    "upsertPlanningResult", "getGenerationExecutionContext", "getReferenceTemplatePreparationExecutionContext",
                    "completeReferenceTemplatePreparation", "completeGeneration", "updateBenchmarkProgress").contains(method.getName())) continue;
            Object[] args = new Object[method.getParameterCount()];
            assertThatThrownBy(() -> method.invoke(projectRuntimeInternalService, args))
                    .isInstanceOf(java.lang.reflect.InvocationTargetException.class)
                    .cause().isInstanceOfSatisfying(com.java.bukae.exception.BusinessException.class,
                            error -> assertThat(error.getErrorCode()).isEqualTo(com.java.bukae.exception.ErrorCode.PROJECT_EXECUTION_RETIRED));
        }
        org.mockito.Mockito.verifyNoInteractions(projectRepository, planAccessService, lifecycleFence);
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

}
