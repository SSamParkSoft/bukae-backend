package com.java.bukae.project.service;

import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.ContentCategory;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.IntakeSubmissionRepository;
import com.java.bukae.project.repository.PlanningMessageRepository;
import com.java.bukae.project.repository.PlanningSessionRepository;
import com.java.bukae.project.repository.PlanningViewRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.exception.BusinessException;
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
class ProjectPlanningServiceTest {

    @Mock
    private ProjectRepository projectRepository;
    @Mock
    private ProjectRetentionGuard projectRetentionGuard;
    @Mock
    private ProjectViewRepository projectViewRepository;
    @Mock
    private IntakeSubmissionRepository intakeSubmissionRepository;
    @Mock
    private PlanningSessionRepository planningSessionRepository;
    @Mock
    private PlanningMessageRepository planningMessageRepository;
    @Mock
    private PlanningViewRepository planningViewRepository;
    @Mock
    private ProjectWorkflowOutboxService projectWorkflowOutboxService;
    @Mock
    private ProjectCommandReservationService commandReservationService;

    @InjectMocks
    private ProjectPlanningService projectPlanningService;

    @Test
    @DisplayName("planning 조회는 결과가 아직 없으면 drafting 상태의 pending 응답을 반환해야 한다")
    void getPlanning_shouldReturnPendingWhenSessionOrViewMissing() {
        Fixture fixture = Fixture.create();

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.empty());
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.empty());

        PlanningResponse response = projectPlanningService.getPlanning(fixture.project.getProjectId(), fixture.userId);

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.candidateAngles()).isEmpty();
        assertThat(response.readyForApproval()).isFalse();
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_READY.name());
    }

    @Test
    @DisplayName("planning 조회는 저장된 planning view와 메시지를 그대로 반환해야 한다")
    void getPlanning_shouldReturnPersistedPlanningView() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);

        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "initial");
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.WAITING_FOR_USER,
                "planning 요약",
                List.of(Map.of(
                        "angle_id", "angle_problem_first",
                        "title", "문제 제기 후 빠른 제품 노출형",
                        "summary", "요약",
                        "recommended", true
                )),
                List.of(Map.of("decision_id", "hook_style", "title", "훅 방향", "options", List.of(), "required", true)),
                List.of(),
                Map.of(
                        "required_slots", List.of("hook_point", "story_direction", "core_message", "target_reaction", "cta_goal"),
                        "missing_slots", List.of("hook_point", "story_direction", "target_reaction")
                ),
                Map.of(
                        "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형"),
                        "quality_scores", Map.of("overall", 0.91),
                        "planning_surface", Map.of(
                                "selection_profile", "problem_first",
                                "winning_angle", Map.of("title", "문제 제기 후 빠른 제품 노출형")
                        ),
                        "evaluation_trace", Map.of("slot_coverage", 0.8),
                        "latency_trace", Map.of("total_latency_ms", 1432)
                )
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of(PlanningMessage.create(
                        session.getPlanningSessionId(),
                        fixture.project.getProjectId(),
                        "assistant",
                        "system_summary",
                        "planning 요약",
                        null
                )));

        PlanningResponse response = projectPlanningService.getPlanning(fixture.project.getProjectId(), fixture.userId);

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.WAITING_FOR_USER.name());
        assertThat(response.candidateAngles()).hasSize(1);
        assertThat(response.candidateAngles().get(0)).containsEntry("angle_id", "angle_problem_first");
        assertThat(response.canonicalSlotState()).containsKey("required_slots");
        assertThat(response.planningArtifacts()).containsKey("winning_angle");
        assertThat(response.planningSurface()).containsEntry("selection_profile", "problem_first");
        assertThat(response.evaluationTrace()).containsEntry("slot_coverage", 0.8);
        assertThat(response.latencyTrace()).containsEntry("total_latency_ms", 1432);
        assertThat(response.messages()).hasSize(1);
    }

    @Test
    @DisplayName("planning 조회는 PT1 실패 상태에서도 200 응답으로 failure surface를 반환해야 한다")
    void getPlanning_shouldReturnFailureSurfaceWhenPlanningFailed() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        fixture.project.markFailed("planning_pt1_failed", "PT1 질문 생성 중 오류가 발생했습니다.");

        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        session.updateStatus(PlanningStatus.FAILED);
        session.updateSummary("PT1 질문 생성 중 오류가 발생했습니다.");

        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.updateFailure(
                session.getPlanningSessionId(),
                PlanningStatus.FAILED,
                "PT1 질문 생성 중 오류가 발생했습니다.",
                "planning_pt1_failed",
                "PT1 질문 생성 중 오류가 발생했습니다.",
                false,
                "잠시 후 다시 시도해 주세요.",
                "intake",
                LocalDateTime.parse("2026-05-12T10:15:30")
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.getPlanning(fixture.project.getProjectId(), fixture.userId);

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.FAILED.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());
        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.FAILED.name());
        assertThat(response.failure()).isNotNull();
        assertThat(response.failure().category()).isEqualTo("planning_pt1_failed");
        assertThat(response.failure().summary()).isEqualTo("PT1 질문 생성 중 오류가 발생했습니다.");
        assertThat(response.failure().retryable()).isFalse();
        assertThat(response.failure().code()).isEqualTo("planning_pt1_failed");
    }

    @Test
    @DisplayName("planning 메시지 제출은 상태를 drafting으로 바꾸고 Temporal signal을 큐잉해야 한다")
    void submitPlanningMessage_shouldQueueTemporalSignalAndReturnPending() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "initial");

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest("CTA를 더 직접적으로 바꿔줘", "free_text")
        );

        ArgumentCaptor<ProjectWorkflowSubmitPlanningMessageSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitPlanningMessageSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(response.readyForApproval()).isFalse();
        assertThat(signalCaptor.getValue().planningSessionId()).isEqualTo(session.getPlanningSessionId());
        assertThat(signalCaptor.getValue().attemptId()).isEqualTo(session.getActiveAttemptId());
        assertThat(signalCaptor.getValue().messageType()).isEqualTo("free_text");
        assertThat(signalCaptor.getValue().message()).isEqualTo("CTA를 더 직접적으로 바꿔줘");
    }

    @Test
    @DisplayName("reference_template 슬롯 값은 generation 시작이 아니라 planning message로 접수해야 한다")
    void submitPlanningMessage_shouldAcceptReferenceTemplateSlotValuesAsPlanningInput() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "reference_template");
        Map<String, Object> slotPayload = Map.of(
                "event_type", "reference_template_slot_values",
                "answer_source", "reference_template",
                "reference_template_preparation_id", UUID.randomUUID().toString(),
                "slot_values", Map.of(
                        "hook_slot", "문제 제기형",
                        "cta_slot", "상세페이지 클릭"
                )
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest(
                        "레퍼런스 템플릿 슬롯 값을 planning 입력으로 제출합니다.",
                        "reference_template_slot_values",
                        slotPayload
                )
        );

        ArgumentCaptor<ProjectWorkflowSubmitPlanningMessageSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitPlanningMessageSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitIntakeSignal.class));

        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(response.currentStep()).isEqualTo(ProjectCurrentStep.PLANNING.name());
        assertThat(response.planningMode()).isEqualTo("finalize");
        assertThat(signalCaptor.getValue().messageType()).isEqualTo("reference_template_slot_values");
        assertThat(signalCaptor.getValue().payload()).containsEntry("event_type", "reference_template_slot_values");
        assertThat(signalCaptor.getValue().payload()).containsEntry("message_type", "reference_template_slot_values");
        assertThat(signalCaptor.getValue().payload()).containsKey("slot_values");
    }

    @Test
    @DisplayName("PT1 slot_answer는 메시지만 저장하고 Temporal signal을 보내지 않아야 한다")
    void submitPlanningMessage_shouldPersistPt1SlotAnswerWithoutTemporalSignal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.WAITING_FOR_USER,
                "PT1 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(Map.of(
                        "questionId", "q_core_subject",
                        "slotKey", "core_subject",
                        "title", "상품 정보 구체화",
                        "question", "상품 정보를 알려주세요."
                )),
                Map.of("missing_slots", List.of("core_subject")),
                Map.of("pt1_question_context", Map.of("mode", "pt1_fast"))
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.findById(session.getPlanningSessionId())).willReturn(Optional.of(session));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest(
                        "상품명: 에리카로봇청소기",
                        "slot_answer",
                        Map.of(
                                "answer_source", "planning_pt1",
                                "question_id", "q_core_subject",
                                "slot_key", "core_subject",
                                "answer_type", "form",
                                "field_values", Map.of(
                                        "product_name", "에리카로봇청소기",
                                        "key_features", "자동청소 자동세척"
                                )
                        )
                )
        );

        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
        verify(planningSessionRepository).incrementTurnCount(session.getPlanningSessionId());
        verify(planningSessionRepository, never()).save(session);
        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.WAITING_FOR_USER.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(response.clarifyingQuestions()).hasSize(1);
    }

    @Test
    @DisplayName("planning_workspace_entered는 PT2 진입 기록만 저장하고 finalize-ready surface로 정리해야 한다")
    void submitPlanningMessage_shouldPersistWorkspaceEnteredWithoutTemporalSignal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.WAITING_FOR_USER,
                "PT1 질문이 준비되었습니다.",
                List.of(),
                List.of(),
                List.of(Map.of(
                        "questionId", "q_core_subject",
                        "slotKey", "core_subject",
                        "title", "상품 정보 구체화",
                        "question", "상품 정보를 알려주세요."
                )),
                Map.of("missing_slots", List.of("core_subject")),
                Map.of("pt1_question_context", Map.of("mode", "pt1_fast"))
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.markWorkspaceEnteredIfWaitingForUser(
                session.getPlanningSessionId(),
                "detail_interview",
                PlanningStatus.WAITING_FOR_USER,
                "최종 기획안 생성 준비가 완료되었습니다.",
                PlanningStatus.WAITING_FOR_USER
        )).willReturn(1);
        session.incrementTurnCount();
        session.updatePlanningMode("detail_interview");
        session.updateSummary("최종 기획안 생성 준비가 완료되었습니다.");
        session.updateStatus(PlanningStatus.WAITING_FOR_USER);
        given(planningSessionRepository.findById(session.getPlanningSessionId())).willReturn(Optional.of(session));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningViewRepository.save(any(PlanningView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest(
                        "AI 기획 pt.1 질문 답변을 마치고 pt.2 대화 단계로 진입합니다.",
                        "planning_workspace_entered",
                        Map.of(
                                "event_type", "planning_workspace_entered",
                                "answer_source", "planning_pt1",
                                "answered_count", 6
                        )
                )
        );

        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.WAITING_FOR_USER.name());
        assertThat(response.planningMode()).isEqualTo("detail_interview");
        assertThat(response.clarifyingQuestions()).isEmpty();
        assertThat(response.planningArtifacts()).containsEntry("ready_to_finalize", true);
        assertThat(response.planningSurface()).containsEntry("ready_to_finalize", true);
    }

    @Test
    @DisplayName("늦게 도착한 planning_workspace_entered는 진행 중인 finalize attempt를 되돌리지 않아야 한다")
    void submitPlanningMessage_shouldNotOverwriteInFlightFinalizeWithLateWorkspaceEntered() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        UUID finalizeAttemptId = UUID.randomUUID();
        session.startAttempt(finalizeAttemptId, PlanningStatus.DRAFTING, "finalize", "최종 기획안을 생성 중입니다.");
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.DRAFTING,
                "최종 기획안을 생성 중입니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of("missing_slots", List.of()),
                Map.of("ready_to_finalize", true)
        );
        planningView.updateActiveAttempt(finalizeAttemptId);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.markWorkspaceEnteredIfWaitingForUser(
                session.getPlanningSessionId(),
                "detail_interview",
                PlanningStatus.WAITING_FOR_USER,
                "최종 기획안 생성 준비가 완료되었습니다.",
                PlanningStatus.WAITING_FOR_USER
        )).willReturn(0);
        given(planningSessionRepository.findById(session.getPlanningSessionId())).willReturn(Optional.of(session));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest(
                        "AI 기획 pt.1 질문 답변을 마치고 pt.2 대화 단계로 진입합니다.",
                        "planning_workspace_entered",
                        Map.of(
                                "event_type", "planning_workspace_entered",
                                "answer_source", "planning_pt1",
                                "answered_count", 8
                        )
                )
        );

        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
        verify(planningSessionRepository, never()).save(session);
        verify(planningViewRepository, never()).save(any(PlanningView.class));
        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.planningMode()).isEqualTo("finalize");
        assertThat(session.getActiveAttemptId()).isEqualTo(finalizeAttemptId);
    }

    @Test
    @DisplayName("planning refresh는 refresh_request signal로 수렴하고 pending 응답을 반환해야 한다")
    void refreshPlanningOptions_shouldQueueRefreshSignal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "initial");

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.save(any(PlanningMessage.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.refreshPlanningOptions(
                fixture.project.getProjectId(),
                fixture.userId,
                new RequestPlanningRefreshRequest("more_options")
        );

        ArgumentCaptor<ProjectWorkflowSubmitPlanningMessageSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitPlanningMessageSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.planningMode()).isEqualTo("more_options");
        assertThat(signalCaptor.getValue().planningSessionId()).isEqualTo(session.getPlanningSessionId());
        assertThat(signalCaptor.getValue().attemptId()).isEqualTo(session.getActiveAttemptId());
        assertThat(signalCaptor.getValue().messageType()).isEqualTo("refresh_request");
        assertThat(signalCaptor.getValue().message()).isEqualTo("refresh_mode=more_options");
    }

    @Test
    @DisplayName("진행 중인 동일 planning 메시지 재요청은 새 메시지와 signal을 만들지 않아야 한다")
    void submitPlanningMessage_shouldReturnPendingForDuplicateInFlightCommand() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "initial");
        session.startAttempt(UUID.randomUUID(), PlanningStatus.DRAFTING, "revise", "요청한 planning 수정 사항을 반영 중입니다.");
        PlanningMessage existingMessage = PlanningMessage.create(
                session.getPlanningSessionId(),
                fixture.project.getProjectId(),
                "user",
                "free_text",
                "CTA를 더 직접적으로 바꿔줘",
                Map.of("message_type", "free_text")
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of(existingMessage));

        PlanningResponse response = projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest("CTA를 더 직접적으로 바꿔줘", "free_text")
        );

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
    }

    @Test
    @DisplayName("진행 중인 동일 planning refresh 재요청은 새 attempt와 signal을 만들지 않아야 한다")
    void refreshPlanningOptions_shouldReturnPendingForDuplicateInFlightCommand() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "initial");
        session.startAttempt(UUID.randomUUID(), PlanningStatus.DRAFTING, "more_options", "새 planning 옵션 세트를 생성 중입니다.");
        PlanningMessage existingMessage = PlanningMessage.create(
                session.getPlanningSessionId(),
                fixture.project.getProjectId(),
                "system",
                "refresh_request",
                "planning 옵션 새로고침을 요청했습니다.",
                Map.of("refresh_mode", "more_options")
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of(existingMessage));

        PlanningResponse response = projectPlanningService.refreshPlanningOptions(
                fixture.project.getProjectId(),
                fixture.userId,
                new RequestPlanningRefreshRequest("more_options")
        );

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.planningMode()).isEqualTo("more_options");
        verify(planningMessageRepository, never()).save(any(PlanningMessage.class));
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
    }

    @Test
    @DisplayName("planning 메시지 제출은 실패한 non-retryable planning 프로젝트에서는 차단해야 한다")
    void submitPlanningMessage_shouldRejectNonRetryableFailedPlanning() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        fixture.project.markFailed("planning_pt1_failed", "PT1 질문 생성 중 오류가 발생했습니다.");

        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.updateFailure(
                session.getPlanningSessionId(),
                PlanningStatus.FAILED,
                "PT1 질문 생성 중 오류가 발생했습니다.",
                "planning_pt1_failed",
                "PT1 질문 생성 중 오류가 발생했습니다.",
                false,
                "잠시 후 다시 시도해 주세요.",
                "intake",
                LocalDateTime.parse("2026-05-12T10:15:30")
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));

        assertThatThrownBy(() -> projectPlanningService.submitPlanningMessage(
                fixture.project.getProjectId(),
                fixture.userId,
                new SubmitPlanningMessageRequest("다시 진행해줘", "free_text")
        ))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("planning 접근 불가")
                .hasMessageContaining("current_status=FAILED")
                .hasMessageContaining("retryable planning failure가 아니면");

        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitPlanningMessageSignal.class));
    }

    @Test
    @DisplayName("planning retry는 retryable dispatch dead-letter 실패를 pending 상태로 복구하고 intake signal을 다시 큐잉해야 한다")
    void retryPlanning_shouldRecoverRetryablePt1FailureAndQueueIntakeSignal() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        fixture.project.markFailed("workflow_dispatch_dead_lettered", "PT1 dispatch가 dead-letter 처리되었습니다.");

        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_fast");
        session.updateStatus(PlanningStatus.FAILED);
        PlanningView planningView = PlanningView.create(fixture.project.getProjectId(), session.getPlanningSessionId());
        planningView.updateFailure(
                session.getPlanningSessionId(),
                PlanningStatus.FAILED,
                "PT1 dispatch가 dead-letter 처리되었습니다.",
                "workflow_dispatch_dead_lettered",
                "PT1 dispatch가 dead-letter 처리되었습니다.",
                true,
                "다시 시도해 주세요.",
                "planning",
                LocalDateTime.parse("2026-05-18T10:15:30")
        );

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(planningView));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningSessionRepository.save(any(PlanningSession.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectRepository.save(any(Project.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningViewRepository.save(any(PlanningView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(projectViewRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(ProjectView.from(fixture.project)));
        given(projectViewRepository.save(any(ProjectView.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.retryPlanning(fixture.project.getProjectId(), fixture.userId);

        ArgumentCaptor<ProjectWorkflowSubmitIntakeSignal> signalCaptor =
                ArgumentCaptor.forClass(ProjectWorkflowSubmitIntakeSignal.class);
        verify(projectWorkflowOutboxService).enqueue(signalCaptor.capture());

        assertThat(response.failure()).isNull();
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(signalCaptor.getValue().intakeSubmissionId()).isEqualTo(fixture.intakeSubmission.getIntakeSubmissionId());
        assertThat(signalCaptor.getValue().category()).isEqualTo(ContentCategory.PRODUCT_PROMOTION.canonicalName());
        assertThat(signalCaptor.getValue().normalizedPayload()).containsKey("__retryAttemptId");
        assertThat(signalCaptor.getValue().normalizedPayload()).containsEntry("__retryReason", "planning_retry");
        assertThat(signalCaptor.getValue().normalizedPayload()).containsKey("attemptId");
        assertThat(session.getActiveAttemptId()).isNotNull();
        assertThat(signalCaptor.getValue().normalizedPayload().get("__retryAttemptId"))
                .isEqualTo(session.getActiveAttemptId().toString());
        assertThat(signalCaptor.getValue().normalizedPayload().get("attemptId"))
                .isEqualTo(session.getActiveAttemptId().toString());
    }

    @Test
    @DisplayName("진행 중인 planning retry 재요청은 새 retry signal을 만들지 않아야 한다")
    void retryPlanning_shouldReturnPendingForDuplicateInFlightRetry() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        PlanningSession session = PlanningSession.create(fixture.project.getProjectId(), "pt1_retry");
        session.startAttempt(UUID.randomUUID(), PlanningStatus.DRAFTING, "pt1_retry", "PT1 질문을 다시 생성 중입니다.");

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));
        given(planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(session));
        given(planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId()))
                .willReturn(List.of());

        PlanningResponse response = projectPlanningService.retryPlanning(fixture.project.getProjectId(), fixture.userId);

        assertThat(response.planningStatus()).isEqualTo(PlanningStatus.DRAFTING.name());
        assertThat(response.projectStatus()).isEqualTo(ProjectStatus.PLANNING_IN_PROGRESS.name());
        verify(projectWorkflowOutboxService, never()).enqueue(any(ProjectWorkflowSubmitIntakeSignal.class));
    }

    @Test
    @DisplayName("planning 불가 상태 예외는 Slack Why에 쓸 수 있는 상세 상태와 다음 액션을 포함해야 한다")
    void getPlanning_shouldThrowDetailedBusinessExceptionWhenProjectStepIsNotEligible() {
        Fixture fixture = Fixture.create();
        fixture.project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);

        given(projectRepository.findById(fixture.project.getProjectId())).willReturn(Optional.of(fixture.project));
        given(intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(fixture.project.getProjectId()))
                .willReturn(Optional.of(fixture.intakeSubmission));

        assertThatThrownBy(() -> projectPlanningService.getPlanning(fixture.project.getProjectId(), fixture.userId))
                .isInstanceOf(BusinessException.class)
                .hasMessageContaining("planning 접근 불가")
                .hasMessageContaining("project_id=" + fixture.project.getProjectId())
                .hasMessageContaining("current_status=BENCHMARK_ANALYZING")
                .hasMessageContaining("current_step=BENCHMARK_ANALYSIS")
                .hasMessageContaining("allowed_statuses=[PLANNING_READY, PLANNING_IN_PROGRESS, BRIEF_REVIEW_READY]")
                .hasMessageContaining("벤치마크 분석이 아직 완료되지 않았습니다");
    }

    private static class Fixture {
        private UUID userId;
        private Project project;
        private IntakeSubmission intakeSubmission;

        private static Fixture create() {
            Fixture fixture = new Fixture();
            fixture.userId = UUID.randomUUID();
            fixture.project = Project.create(fixture.userId, "테스트");
            fixture.project.updateStatus(ProjectStatus.PLANNING_READY, ProjectCurrentStep.PLANNING);
            fixture.intakeSubmission = IntakeSubmission.create(
                    fixture.project.getProjectId(),
                    ContentCategory.PRODUCT_PROMOTION,
                    1,
                    Map.of("product_name", "테스트 상품"),
                    Map.of("required_fields_completed", true)
            );
            return fixture;
        }
    }
}
