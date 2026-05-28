package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.RequestPlanningRefreshRequest;
import com.java.bukae.project.dto.request.SubmitPlanningMessageRequest;
import com.java.bukae.project.dto.response.PlanningMessageResponse;
import com.java.bukae.project.dto.response.PlanningResponse;
import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.PlanningMessage;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.PlanningView;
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
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectPlanningService {

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final IntakeSubmissionRepository intakeSubmissionRepository;
    private final PlanningSessionRepository planningSessionRepository;
    private final PlanningMessageRepository planningMessageRepository;
    private final PlanningViewRepository planningViewRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final ProjectCommandReservationService commandReservationService;

    private static final String FINALIZE_PLANNING_MESSAGE_TYPE = "finalize_planning";
    private static final String REFERENCE_TEMPLATE_SLOT_VALUES_MESSAGE_TYPE = "reference_template_slot_values";
    private static final String PLANNING_WORKSPACE_ENTERED_MESSAGE_TYPE = "planning_workspace_entered";

    public PlanningResponse getPlanning(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ensurePlanningReadable(projectId, project);

        PlanningSession session = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);

        if (session == null || planningView == null) {
            return buildPendingPlanningResponse(project, session, "planning 결과를 준비 중입니다.");
        }

        return buildPlanningResponse(project, session, planningView);
    }

    @Transactional
    public PlanningResponse submitPlanningMessage(
            UUID projectId,
            UUID userId,
            SubmitPlanningMessageRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ensurePlanningMutable(projectId, project);

        PlanningSession session = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseGet(() -> planningSessionRepository.save(PlanningSession.create(projectId, "revise")));
        String messageType = request.messageType().trim();
        Map<String, Object> messagePayload = buildPlanningMessagePayload(request);

        if (isFinalizePlanningMessage(messageType) && isFinalizeAlreadyDispatched(project, session)) {
            log.info("planning finalize 중복 요청 무시: project_id={} planning_session_id={} project_status={} session_status={}",
                    projectId,
                    session.getPlanningSessionId(),
                    project.getStatus(),
                    session.getStatus());
            PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
            if (planningView != null) {
                return buildPlanningResponse(project, session, planningView);
            }
            return buildPendingPlanningResponse(project, session, "최종 기획안을 생성 중입니다.");
        }

        String planningMode = isFinalizePlanningMessage(messageType) ? "finalize" : "revise";
        String pendingSummary = isFinalizePlanningMessage(messageType)
                ? "최종 기획안을 생성 중입니다."
                : "요청한 planning 수정 사항을 반영 중입니다.";
        if (isDuplicateInFlightPlanningCommand(session, planningMode, messageType, request.message().trim(), messagePayload)) {
            log.info("planning in-flight 중복 요청 무시: project_id={} planning_session_id={} message_type={} planning_mode={}",
                    projectId, session.getPlanningSessionId(), messageType, planningMode);
            return buildPendingPlanningResponse(project, session, pendingSummary);
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "planning_message",
                Map.of(
                        "planningSessionId", session.getPlanningSessionId().toString(),
                        "planningMode", planningMode,
                        "messageType", messageType,
                        "message", request.message().trim(),
                        "payload", messagePayload
                )
        );

        log.info("planning message 접수: project_id={} planning_session_id={} message_type={} message_length={} payload_keys={} event_type={} answer_source={} slot_key={} question_id={}",
                projectId,
                session.getPlanningSessionId(),
                messageType,
                request.message().trim().length(),
                messagePayload.keySet(),
                traceValue(messagePayload.get("event_type")),
                traceValue(messagePayload.get("answer_source")),
                traceValue(messagePayload.get("slot_key")),
                traceValue(messagePayload.get("question_id")));
        planningMessageRepository.save(PlanningMessage.create(
                session.getPlanningSessionId(),
                projectId,
                "user",
                messageType,
                request.message().trim(),
                messagePayload.isEmpty() ? null : messagePayload
        ));

        if (isPlanningPt1SlotAnswer(messageType, messagePayload)) {
            planningSessionRepository.incrementTurnCount(session.getPlanningSessionId());
            PlanningSession responseSession = reloadPlanningSessionOrFallback(session);
            PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
            log.info("planning PT1 slot_answer 저장 완료 - Temporal signal 생략: project_id={} planning_session_id={} slot_key={} question_id={}",
                    projectId,
                    session.getPlanningSessionId(),
                    traceValue(messagePayload.get("slot_key")),
                    traceValue(messagePayload.get("question_id")));
            if (planningView != null) {
                return buildPlanningResponse(project, responseSession, planningView);
            }
            return buildPendingPlanningResponse(project, responseSession, "PT1 답변을 저장했습니다.");
        }

        if (isPlanningWorkspaceEnteredMessage(messageType, messagePayload)) {
            int updated = planningSessionRepository.markWorkspaceEnteredIfWaitingForUser(
                    session.getPlanningSessionId(),
                    "detail_interview",
                    PlanningStatus.WAITING_FOR_USER,
                    "최종 기획안 생성 준비가 완료되었습니다.",
                    PlanningStatus.WAITING_FOR_USER
            );
            PlanningSession responseSession = reloadPlanningSessionOrFallback(session);

            PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
            if (updated > 0 && planningView != null) {
                markPlanningWorkspaceReadyToFinalize(responseSession, planningView);
                planningViewRepository.save(planningView);
            } else if (updated == 0) {
                log.info("planning workspace entered projection update skipped because planning attempt is already in-flight: project_id={} planning_session_id={} current_status={} current_mode={}",
                        projectId,
                        responseSession.getPlanningSessionId(),
                        responseSession.getStatus(),
                        responseSession.getPlanningMode());
            }

            log.info("planning workspace entered 저장 완료 - Temporal signal 생략: project_id={} planning_session_id={} answered_count={}",
                    projectId,
                    session.getPlanningSessionId(),
                    traceValue(messagePayload.get("answered_count")));
            if (planningView != null) {
                return buildPlanningResponse(project, responseSession, planningView);
            }
            return buildPendingPlanningResponse(project, responseSession, "최종 기획안 생성 준비가 완료되었습니다.");
        }

        session.incrementTurnCount();
        UUID attemptId = UUID.randomUUID();
        session.startAttempt(attemptId, PlanningStatus.DRAFTING, planningMode, pendingSummary);
        planningSessionRepository.save(session);

        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, pendingSummary);
        projectViewRepository.save(projectView);

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                session.getPlanningSessionId(),
                attemptId,
                messageType,
                request.message().trim(),
                messagePayload
        ));
        log.info("planning workflow signal 전송 완료: project_id={} planning_session_id={} message_type={} planning_mode={} pending_summary={}",
                projectId,
                session.getPlanningSessionId(),
                messageType,
                planningMode,
                pendingSummary);

        return buildPendingPlanningResponse(project, session, pendingSummary);
    }

    @Transactional
    public PlanningResponse refreshPlanningOptions(
            UUID projectId,
            UUID userId,
            RequestPlanningRefreshRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ensurePlanningMutable(projectId, project);

        PlanningSession session = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseGet(() -> planningSessionRepository.save(PlanningSession.create(projectId, request.refreshMode().trim())));
        String refreshMode = request.refreshMode().trim();
        Map<String, Object> refreshPayload = Map.of("refresh_mode", refreshMode);

        if (isDuplicateInFlightPlanningCommand(
                session,
                refreshMode,
                "refresh_request",
                "planning 옵션 새로고침을 요청했습니다.",
                refreshPayload
        )) {
            log.info("planning refresh in-flight 중복 요청 무시: project_id={} planning_session_id={} refresh_mode={}",
                    projectId, session.getPlanningSessionId(), refreshMode);
            return buildPendingPlanningResponse(project, session, "새 planning 옵션 세트를 생성 중입니다.");
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "planning_refresh",
                Map.of(
                        "planningSessionId", session.getPlanningSessionId().toString(),
                        "refreshMode", refreshMode,
                        "payload", refreshPayload
                )
        );

        UUID attemptId = UUID.randomUUID();
        session.startAttempt(attemptId, PlanningStatus.DRAFTING, refreshMode, "새 planning 옵션 세트를 생성 중입니다.");
        planningSessionRepository.save(session);

        planningMessageRepository.save(PlanningMessage.create(
                session.getPlanningSessionId(),
                projectId,
                "system",
                "refresh_request",
                "planning 옵션 새로고침을 요청했습니다.",
                refreshPayload
        ));

        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "새 planning 옵션 세트를 생성 중입니다.");
        projectViewRepository.save(projectView);

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowSubmitPlanningMessageSignal(
                projectId,
                session.getPlanningSessionId(),
                attemptId,
                "refresh_request",
                "refresh_mode=" + refreshMode,
                Map.of("refresh_mode", refreshMode, "message_type", "refresh_request")
        ));

        return buildPendingPlanningResponse(project, session, "새 planning 옵션 세트를 생성 중입니다.");
    }

    @Transactional
    public PlanningResponse retryPlanning(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        IntakeSubmission latestIntake = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        "planning 재시도 불가: intake 제출이 아직 없습니다."
                ));
        PlanningSession existingSession = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        if (project.getStatus() == ProjectStatus.PLANNING_IN_PROGRESS
                && project.getCurrentStep() == ProjectCurrentStep.PLANNING
                && existingSession != null
                && existingSession.getStatus() == PlanningStatus.DRAFTING
                && "pt1_retry".equalsIgnoreCase(nullToEmpty(existingSession.getPlanningMode()))) {
            log.info("planning retry in-flight 중복 요청 무시: project_id={} planning_session_id={}",
                    projectId, existingSession.getPlanningSessionId());
            return buildPendingPlanningResponse(project, existingSession, "PT1 질문을 다시 생성 중입니다.");
        }
        PlanningView planningView = planningViewRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        "planning 재시도 불가: 실패한 planning 상태가 없습니다."
                ));

        if (project.getStatus() != ProjectStatus.FAILED
                || project.getCurrentStep() != ProjectCurrentStep.PLANNING
                || !Boolean.TRUE.equals(planningView.getFailureRetryable())
                || !"planning".equalsIgnoreCase(nullToEmpty(planningView.getFailureSource()))
                || !isPt1RetryFailureCategory(planningView.getFailureCategory())) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    "planning 재시도 불가: retryable PT1 planning failure 상태에서만 다시 시도할 수 있습니다."
                            + " project_id=" + projectId
                            + ", current_status=" + project.getStatus()
                            + ", current_step=" + project.getCurrentStep()
                            + ", failure_source=" + planningView.getFailureSource()
                            + ", failure_category=" + planningView.getFailureCategory()
            );
        }
        commandReservationService.reserveOrThrow(
                projectId,
                userId,
                "planning_retry",
                Map.of(
                        "intakeSubmissionId", latestIntake.getIntakeSubmissionId().toString(),
                        "failureCategory", nullToEmpty(planningView.getFailureCategory()),
                        "failureSource", nullToEmpty(planningView.getFailureSource())
                )
        );

        UUID attemptId = UUID.randomUUID();
        PlanningSession session = existingSession != null ? existingSession : PlanningSession.create(projectId, "pt1_retry");
        session.startAttempt(attemptId, PlanningStatus.DRAFTING, "pt1_retry", "PT1 질문을 다시 생성 중입니다.");
        planningSessionRepository.save(session);

        project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        projectRepository.save(project);

        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.DRAFTING,
                "PT1 질문을 다시 생성 중입니다.",
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of("retry_source", "planning_retry", "previous_failure_category", nullToEmpty(planningView.getFailureCategory()))
        );
        planningView.updateActiveAttempt(attemptId);
        planningViewRepository.save(planningView);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "PT1 질문을 다시 생성 중입니다.");
        projectViewRepository.save(projectView);

        Map<String, Object> retryPayload = new LinkedHashMap<>(
                latestIntake.getNormalizedFormPayload() != null ? latestIntake.getNormalizedFormPayload() : Map.of()
        );
        retryPayload.put("attemptId", attemptId.toString());
        retryPayload.put("__retryAttemptId", attemptId.toString());
        retryPayload.put("__retryReason", "planning_retry");

        projectWorkflowOutboxService.enqueue(new ProjectWorkflowSubmitIntakeSignal(
                projectId,
                latestIntake.getIntakeSubmissionId(),
                latestIntake.getCategory().canonicalName(),
                retryPayload
        ));

        return buildPendingPlanningResponse(project, session, "PT1 질문을 다시 생성 중입니다.");
    }

    private boolean isPt1RetryFailureCategory(String failureCategory) {
        String category = nullToEmpty(failureCategory).toLowerCase();
        return category.equals("planning_pt1_failed")
                || category.equals("workflow_dispatch_dead_lettered")
                || category.equals("llm_timeout")
                || category.equals("llm_rate_limited")
                || category.equals("llm_structured_output_failed");
    }

    private PlanningResponse buildPlanningResponse(Project project, PlanningSession session, PlanningView planningView) {
        PlanningView resolvedPlanningView = planningView != null
                ? planningView
                : planningViewRepository.findById(project.getProjectId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "planning view를 찾을 수 없습니다."));

        List<PlanningMessageResponse> messages = planningMessageRepository
                .findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId())
                .stream()
                .map(PlanningMessageResponse::from)
                .toList();

        return new PlanningResponse(
                project.getProjectId(),
                session.getPlanningSessionId(),
                resolvedPlanningView.getPlanningStatus().name(),
                session.getPlanningMode(),
                resolvedPlanningView.getLatestSummary(),
                resolvedPlanningView.getCandidateAngles(),
                resolvedPlanningView.getDecisionCards(),
                resolvedPlanningView.getClarifyingQuestions(),
                resolvedPlanningView.getCanonicalSlotState() != null ? resolvedPlanningView.getCanonicalSlotState() : Map.of(),
                resolvedPlanningView.getPlanningArtifacts() != null ? resolvedPlanningView.getPlanningArtifacts() : Map.of(),
                copyObjectMap(resolvePlanningArtifacts(resolvedPlanningView).get("planning_surface")),
                copyObjectMap(resolvePlanningArtifacts(resolvedPlanningView).get("evaluation_trace")),
                copyObjectMap(resolvePlanningArtifacts(resolvedPlanningView).get("latency_trace")),
                messages,
                resolvedPlanningView.getPlanningStatus() == PlanningStatus.READY_FOR_APPROVAL,
                resolvedPlanningView.getFailureSummary() != null
                        ? new FailureSurfaceResponse(
                                project.getCurrentStep() != null ? project.getCurrentStep().name() : null,
                                resolvedPlanningView.getFailureCategory(),
                                resolvedPlanningView.getFailureSummary(),
                                resolvedPlanningView.getFailureRetryable(),
                                resolvedPlanningView.getFailureSuggestedAction(),
                                resolvedPlanningView.getFailureSource(),
                                resolvedPlanningView.getFailureOccurredAt(),
                                project.getLastErrorCode(),
                                project.getLastErrorMessage()
                        )
                        : null,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    private PlanningResponse buildPendingPlanningResponse(Project project, PlanningSession session, String summary) {
        List<PlanningMessageResponse> messages = session == null
                ? List.of()
                : planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId())
                .stream()
                .map(PlanningMessageResponse::from)
                .toList();

        return new PlanningResponse(
                project.getProjectId(),
                session != null ? session.getPlanningSessionId() : null,
                session != null && session.getStatus() != null ? session.getStatus().name() : PlanningStatus.DRAFTING.name(),
                session != null && session.getPlanningMode() != null ? session.getPlanningMode() : "initial",
                summary,
                List.of(),
                List.of(),
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                messages,
                false,
                null,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
    }

    private Map<String, Object> resolvePlanningArtifacts(PlanningView planningView) {
        return planningView.getPlanningArtifacts() != null ? planningView.getPlanningArtifacts() : Map.of();
    }

    private Map<String, Object> buildPlanningMessagePayload(SubmitPlanningMessageRequest request) {
        Map<String, Object> payload = new LinkedHashMap<>();
        if (request.payload() != null) {
            for (Map.Entry<String, Object> entry : request.payload().entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    payload.put(entry.getKey(), entry.getValue());
                }
            }
        }
        payload.putIfAbsent("message_type", request.messageType().trim());
        return payload;
    }

    private String traceValue(Object value) {
        if (value == null) {
            return "";
        }
        String normalized = value.toString().trim();
        return normalized.length() > 120 ? normalized.substring(0, 120) + "..." : normalized;
    }

    private String nullToEmpty(String value) {
        return value != null ? value : "";
    }

    private boolean isDuplicateInFlightPlanningCommand(
            PlanningSession session,
            String planningMode,
            String messageType,
            String message,
            Map<String, Object> payload
    ) {
        if (session.getStatus() != PlanningStatus.DRAFTING
                || !planningMode.equalsIgnoreCase(nullToEmpty(session.getPlanningMode()))) {
            return false;
        }
        return planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(session.getPlanningSessionId())
                .stream()
                .reduce((first, second) -> second)
                .filter(latest -> latestMessageMatches(latest, messageType, message, payload))
                .isPresent();
    }

    private boolean latestMessageMatches(
            PlanningMessage latest,
            String messageType,
            String message,
            Map<String, Object> payload
    ) {
        Map<String, Object> latestPayload = latest.getPayload() != null ? latest.getPayload() : Map.of();
        Map<String, Object> requestedPayload = payload != null ? payload : Map.of();
        return Objects.equals(latest.getMessageType(), messageType)
                && Objects.equals(latest.getContent(), message)
                && Objects.equals(latestPayload, requestedPayload);
    }

    private boolean isFinalizePlanningMessage(String messageType) {
        return FINALIZE_PLANNING_MESSAGE_TYPE.equals(messageType)
                || REFERENCE_TEMPLATE_SLOT_VALUES_MESSAGE_TYPE.equals(messageType);
    }

    private boolean isPlanningWorkspaceEnteredMessage(String messageType, Map<String, Object> payload) {
        if (PLANNING_WORKSPACE_ENTERED_MESSAGE_TYPE.equals(messageType)) {
            return true;
        }
        return PLANNING_WORKSPACE_ENTERED_MESSAGE_TYPE.equals(stringPayloadValue(payload, "event_type"))
                || PLANNING_WORKSPACE_ENTERED_MESSAGE_TYPE.equals(stringPayloadValue(payload, "eventType"));
    }

    private boolean isPlanningPt1SlotAnswer(String messageType, Map<String, Object> payload) {
        if (!"slot_answer".equals(messageType)) {
            return false;
        }
        return "planning_pt1".equals(stringPayloadValue(payload, "answer_source"))
                || "planning_pt1".equals(stringPayloadValue(payload, "answerSource"));
    }

    private String stringPayloadValue(Map<String, Object> payload, String key) {
        Object value = payload.get(key);
        return value != null ? String.valueOf(value).trim() : "";
    }

    private void markPlanningWorkspaceReadyToFinalize(PlanningSession session, PlanningView planningView) {
        Map<String, Object> planningArtifacts = copyObjectMap(planningView.getPlanningArtifacts());
        Map<String, Object> planningSurface = copyObjectMap(planningArtifacts.get("planning_surface"));
        Map<String, Object> detailGapState = copyObjectMap(planningArtifacts.get("detail_gap_state"));

        detailGapState.put("is_sufficient", true);
        detailGapState.put("remaining_gap_count", 0);
        detailGapState.put("gaps", List.of());
        detailGapState.put("next_question", Map.of());

        planningSurface.put("ready_to_finalize", true);
        planningSurface.put("detail_gap_state", detailGapState);

        planningArtifacts.put("ready_to_finalize", true);
        planningArtifacts.put("detail_gap_state", detailGapState);
        planningArtifacts.put("planning_surface", planningSurface);

        planningView.update(
                session.getPlanningSessionId(),
                PlanningStatus.WAITING_FOR_USER,
                "최종 기획안 생성 준비가 완료되었습니다.",
                planningView.getCandidateAngles() != null ? planningView.getCandidateAngles() : List.of(),
                planningView.getDecisionCards() != null ? planningView.getDecisionCards() : List.of(),
                List.of(),
                planningView.getCanonicalSlotState() != null ? planningView.getCanonicalSlotState() : Map.of(),
                planningArtifacts
        );
    }

    private PlanningSession reloadPlanningSessionOrFallback(PlanningSession session) {
        Optional<PlanningSession> reloaded = planningSessionRepository.findById(session.getPlanningSessionId());
        if (reloaded == null) {
            return session;
        }
        return reloaded.orElse(session);
    }

    private boolean isFinalizeAlreadyDispatched(Project project, PlanningSession session) {
        return "finalize".equalsIgnoreCase(session.getPlanningMode())
                && (session.getStatus() == PlanningStatus.DRAFTING
                || session.getStatus() == PlanningStatus.READY_FOR_APPROVAL
                || project.getStatus() == ProjectStatus.BRIEF_REVIEW_READY);
    }

    private Map<String, Object> copyObjectMap(Object rawValue) {
        Map<String, Object> normalized = new java.util.LinkedHashMap<>();
        if (!(rawValue instanceof Map<?, ?> source)) {
            return normalized;
        }

        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private void ensurePlanningReadable(UUID projectId, Project project) {
        ensureLatestIntakeExists(projectId, project);
        if (isFailedPlanningProject(project)) {
            return;
        }
        ensureActivePlanningStatus(projectId, project);
    }

    private void ensurePlanningMutable(UUID projectId, Project project) {
        ensureLatestIntakeExists(projectId, project);
        if (project.getStatus() == ProjectStatus.FAILED && isRetryablePlanningFailure(projectId, project)) {
            return;
        }
        ensureActivePlanningStatus(projectId, project);
    }

    private void ensureLatestIntakeExists(UUID projectId, Project project) {
        if (intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId).isEmpty()) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    "planning 접근 불가: intake 제출이 아직 없습니다. "
                            + "project_id=" + projectId
                            + ", current_status=" + project.getStatus()
                            + ", current_step=" + project.getCurrentStep()
                            + ", required_before_planning=latest intake submission exists"
                            + ", next_action=프론트는 intake 제출 완료 후 GET /planning 또는 POST /planning/messages를 호출해야 합니다."
            );
        }
    }

    private void ensureActivePlanningStatus(UUID projectId, Project project) {
        if (project.getStatus() != ProjectStatus.PLANNING_READY
                && project.getStatus() != ProjectStatus.PLANNING_IN_PROGRESS
                && project.getStatus() != ProjectStatus.BRIEF_REVIEW_READY) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, buildPlanningIneligibleMessage(projectId, project));
        }
    }

    private String buildPlanningIneligibleMessage(UUID projectId, Project project) {
        return "planning 접근 불가: 현재 프로젝트 단계에서는 planning API를 사용할 수 없습니다."
                + " project_id=" + projectId
                + ", current_status=" + project.getStatus()
                + ", current_step=" + project.getCurrentStep()
                + ", allowed_statuses=[PLANNING_READY, PLANNING_IN_PROGRESS, BRIEF_REVIEW_READY]"
                + ", retryable_failed_planning_allowed=true"
                + ", next_action=" + planningNextAction(project);
    }

    private boolean isFailedPlanningProject(Project project) {
        return project.getStatus() == ProjectStatus.FAILED
                && project.getCurrentStep() == ProjectCurrentStep.PLANNING;
    }

    private String planningNextAction(Project project) {
        ProjectStatus status = project.getStatus();
        ProjectCurrentStep currentStep = project.getCurrentStep();
        if (status == ProjectStatus.CREATED || currentStep == ProjectCurrentStep.PROJECT_CREATED) {
            return "프로젝트 생성 직후입니다. benchmark URL 제출부터 진행해야 합니다.";
        }
        if (status == ProjectStatus.BENCHMARK_SUBMITTED || status == ProjectStatus.BENCHMARK_ANALYZING
                || currentStep == ProjectCurrentStep.BENCHMARK_ANALYSIS) {
            return "벤치마크 분석이 아직 완료되지 않았습니다. 분석 완료 후 intake 단계로 이동해야 합니다.";
        }
        if (status == ProjectStatus.BENCHMARK_READY || status == ProjectStatus.INTAKE_READY
                || currentStep == ProjectCurrentStep.INTAKE_FORM) {
            return "intake 제출을 완료해 프로젝트를 PLANNING_READY 상태로 전환해야 합니다.";
        }
        if (status == ProjectStatus.BRIEF_APPROVED || status == ProjectStatus.GENERATION_IN_PROGRESS
                || currentStep == ProjectCurrentStep.GENERATION) {
            return "이미 planning 이후 단계입니다. generation/brief API를 사용하거나 revision 진입 API를 통해 planning으로 되돌려야 합니다.";
        }
        if (status == ProjectStatus.COMPLETED || currentStep == ProjectCurrentStep.RESULT) {
            return "이미 완료된 프로젝트입니다. 결과 조회 또는 새 프로젝트 생성을 사용해야 합니다.";
        }
        if (status == ProjectStatus.CANCELLED) {
            return "취소된 프로젝트입니다. planning을 재개할 수 없습니다.";
        }
        if (status == ProjectStatus.FAILED) {
            return "실패한 프로젝트입니다. retryable planning failure가 아니면 해당 단계의 재시도 API 또는 새 프로젝트 생성이 필요합니다.";
        }
        return "현재 status/current_step에 맞는 선행 단계를 완료한 뒤 planning API를 호출해야 합니다.";
    }

    private boolean isRetryablePlanningFailure(UUID projectId, Project project) {
        if (project.getCurrentStep() != ProjectCurrentStep.PLANNING) {
            return false;
        }
        PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
        return planningView != null && Boolean.TRUE.equals(planningView.getFailureRetryable());
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));

        if (!project.getUserId().equals(userId)) {
            log.warn("프로젝트 접근 차단: project_id={}, requester={}, owner={}",
                    projectId, userId, project.getUserId());
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "해당 프로젝트에 접근할 권한이 없습니다.");
        }
        return project;
    }

}
