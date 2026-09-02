package com.java.bukae.project.runtime;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.request.ReferenceTemplatePreparationCompleteRequest;
import com.java.bukae.project.dto.internal.response.BenchmarkExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.PlanningExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.PlanningResultPersistenceResponse;
import com.java.bukae.project.dto.internal.response.ReferenceTemplatePreparationExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.ProjectFailureRecordResponse;
import com.java.bukae.project.entity.BenchmarkAnalysisView;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.BenchmarkTranscriptUnitTrace;
import com.java.bukae.project.entity.BriefStatus;
import com.java.bukae.project.entity.BriefVersion;
import com.java.bukae.project.entity.BriefView;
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
import com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceTemplatePreparation;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.user.entity.credit.CreditEvent;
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
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.project.service.ProjectRetentionSnapshotService;
import com.java.bukae.project.service.ProjectRetentionGuard;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditTier;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.format.DateTimeParseException;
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
public class ProjectRuntimeInternalService {

    private static final String DEFAULT_BENCHMARK_ANALYSIS_VERSION = "temporal.benchmark.v3";
    private static final String BENCHMARK_TRANSCRIPT_UNIT_TRACE_KEY = "benchmark_transcript_unit_trace";

    private static final List<String> BENCHMARK_RAW_PAYLOAD_STRIP_KEYS = List.of(
            BENCHMARK_TRANSCRIPT_UNIT_TRACE_KEY,
            "scene_script_resolution_debug",
            "benchmark_subtitle_ocr_raw_payload"
    );

    private static final ObjectMapper CANONICAL_OBJECT_MAPPER = JsonMapper.builder()
            .configure(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS, true)
            .build();

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final ProjectRuntimeCallbackReceiptRepository callbackReceiptRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;
    private final BenchmarkTranscriptUnitTraceRepository benchmarkTranscriptUnitTraceRepository;
    private final IntakeSubmissionRepository intakeSubmissionRepository;
    private final ProductFactSheetRepository productFactSheetRepository;
    private final PlanningSessionRepository planningSessionRepository;
    private final PlanningMessageRepository planningMessageRepository;
    private final PlanningViewRepository planningViewRepository;
    private final BriefVersionRepository briefVersionRepository;
    private final BriefViewRepository briefViewRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GeneratedArtifactRepository generatedArtifactRepository;
    private final GenerationViewRepository generationViewRepository;
    private final ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    @Autowired(required = false)
    private ReferenceAnalysisRepository referenceAnalysisRepository;
    private final BenchmarkExecutionContextAssembler benchmarkExecutionContextAssembler;
    private final PlanningExecutionContextAssembler planningExecutionContextAssembler;
    private final GenerationExecutionContextAssembler generationExecutionContextAssembler;
    @Autowired(required = false)
    private ReferenceGenerationExecutionContextAssembler referenceGenerationExecutionContextAssembler;
    private final ProductEventRecorder productEventRecorder;
    private final CreditService creditService;
    private final CreditCostPolicy creditCostPolicy;
    private final AccountLifecycleFence lifecycleFence;
    private final ProjectRetentionSnapshotService projectRetentionSnapshotService;
    private final ProjectRetentionGuard projectRetentionGuard;
    @Autowired(required = false)
    private GenerationTimeoutMetrics generationTimeoutMetrics;

    public BenchmarkExecutionContextResponse getBenchmarkExecutionContext(UUID projectId) {
        Project project = findProject(projectId);
        projectRetentionGuard.requireAccessible(project);
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));
        return benchmarkExecutionContextAssembler.assemble(project, submission);
    }

    @Transactional
    public void completeBenchmarkAnalysis(UUID projectId, BenchmarkAnalysisCompleteRequest request) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (!projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 benchmark analysis 완료 콜백을 무시합니다: project_id={}", projectId);
            return;
        }
        if (project.getStatus() == ProjectStatus.CANCELLED || project.getStatus() == ProjectStatus.FAILED) {
            log.info("종료된 프로젝트의 benchmark analysis 완료를 무시합니다: project_id={} status={}",
                    projectId, project.getStatus());
            return;
        }
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                        request.benchmarkSubmissionId(), projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));
        if (submission.getStatus() == BenchmarkSubmissionStatus.FAILED) {
            log.info("실패 정산된 benchmark 완료 콜백을 무시합니다: project_id={} benchmark_submission_id={}",
                    projectId, submission.getBenchmarkSubmissionId());
            return;
        }
        if (!claimRuntimeCallback(
                projectId,
                "benchmark_complete",
                benchmarkCompleteIdempotencyKey(projectId, request),
                Map.of(
                        "benchmarkSubmissionId", request.benchmarkSubmissionId().toString(),
                            "analysisVersion", defaultIfBlank(request.analysisVersion(), DEFAULT_BENCHMARK_ANALYSIS_VERSION)
                )
        )) {
            log.info("중복 benchmark analysis 완료 receipt를 무시합니다: project_id={} benchmark_submission_id={}",
                    projectId, request.benchmarkSubmissionId());
            return;
        }
        if (isDuplicateBenchmarkCompletion(project, submission)) {
            log.info("중복 benchmark analysis 완료 콜백을 무시합니다: project_id={} benchmark_submission_id={}",
                    projectId, submission.getBenchmarkSubmissionId());
            return;
        }

        Map<String, Object> analysisRawPayload = sanitizedBenchmarkAnalysisRawPayload(request.analysisRawPayload());
        Map<String, Object> transcriptUnitTracePayload = objectMap(
                request.analysisRawPayload() != null
                        ? request.analysisRawPayload().get(BENCHMARK_TRANSCRIPT_UNIT_TRACE_KEY)
                        : null
        );
        CreditEvent creditSettlement = settleAnalysisCredit(project.getUserId(), submission, analysisRawPayload);
        if (creditSettlement != null
                && !Objects.equals(creditSettlement.getCommittedAmount(), submission.getAnalysisCreditCost())) {
            log.warn("이미 반환된 benchmark 예약의 완료 콜백을 거부합니다: project_id={} benchmark_submission_id={}",
                    projectId, submission.getBenchmarkSubmissionId());
            return;
        }

        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion(hasText(request.analysisVersion()) ? request.analysisVersion().trim() : DEFAULT_BENCHMARK_ANALYSIS_VERSION)
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(parseCategoryOrNull(request.videoTypeGuess()))
                .hookSummary(trimToNull(request.hookSummary()))
                .editPace(trimToNull(request.editPace()))
                .subtitleStyleSummary(trimToNull(request.subtitleStyleSummary()))
                .narrationStyleSummary(trimToNull(request.narrationStyleSummary()))
                .persuasionStructureSummary(trimToNull(request.persuasionStructureSummary()))
                .targetAudienceGuess(trimToNull(request.targetAudienceGuess()))
                .adaptableElements(safeStringList(request.adaptableElements()))
                .doNotCopyElements(safeStringList(request.doNotCopyElements()))
                .benchmarkProfile(copyMap(request.benchmarkProfile()))
                .benchmarkDna(copyMap(request.benchmarkDna()))
                .riskReport(copyMap(request.riskReport()))
                .analysisRawPayload(analysisRawPayload)
                .completedAt(LocalDateTime.now())
                .build();
        benchmarkAnalysisRepository.save(analysis);
        persistTranscriptUnitTrace(analysis, transcriptUnitTracePayload);

        BenchmarkAnalysisView benchmarkAnalysisView = benchmarkAnalysisViewRepository.findById(projectId)
                .orElseGet(() -> BenchmarkAnalysisView.create(projectId));
        benchmarkAnalysisView.update(analysis);
        benchmarkAnalysisViewRepository.save(benchmarkAnalysisView);

        submission.updateStatus(BenchmarkSubmissionStatus.COMPLETED);
        benchmarkSubmissionRepository.save(submission);

        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "분석이 완료되었습니다. 기획 프리세팅을 입력해 주세요.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.BENCHMARK_ANALYSIS_COMPLETED,
                "벤치마크 분석이 완료되었습니다.",
                Map.of(
                        "benchmarkAnalysisId", analysis.getBenchmarkAnalysisId().toString(),
                        "analysisVersion", analysis.getAnalysisVersion()
                )
        ));
        recordProjectEventAfterCommit(
                "benchmark:analysis_complete",
                project.getUserId(),
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "benchmark_analysis_id", analysis.getBenchmarkAnalysisId().toString(),
                        "analysis_version", analysis.getAnalysisVersion(),
                        "cache_hit", false
                )
        );
        logOperationalStageEvent(
                "stage.completed",
                "benchmark.result.persist",
                projectId,
                submission.getBenchmarkSubmissionId().toString(),
                null,
                null,
                null,
                null
        );
    }

    public PlanningExecutionContextResponse getPlanningExecutionContext(UUID projectId) {
        Project project = findProject(projectId);
        projectRetentionGuard.requireAccessible(project);
        BenchmarkAnalysis benchmarkAnalysis = benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                        projectId,
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
        IntakeSubmission intakeSubmission = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "intake submission을 찾을 수 없습니다."));
        ProductFactSheet factSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "product fact sheet를 찾을 수 없습니다."));
        PlanningSession planningSession = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
        BriefVersion latestBrief = briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElse(null);
        ReferenceTemplatePreparation referenceTemplatePreparation = referenceTemplatePreparationRepository
                .findTopByProjectIdAndBenchmarkAnalysisIdAndStatusInOrderByCreatedAtDesc(
                        projectId,
                        benchmarkAnalysis.getBenchmarkAnalysisId(),
                        List.of(ReferenceTemplatePreparationStatus.COMPLETED)
                )
                .orElse(null);
        return planningExecutionContextAssembler.assemble(
                project,
                benchmarkAnalysis,
                intakeSubmission,
                factSheet,
                planningView,
                planningSession,
                latestBrief,
                referenceTemplatePreparation
        );
    }

    @Transactional
    public PlanningResultPersistenceResponse upsertPlanningResult(UUID projectId, PlanningResultUpsertRequest request) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (!projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 planning result 콜백을 무시합니다: project_id={}", projectId);
            return ignoredPlanningResponse("PROJECT_EXPIRED", project, null, request);
        }
        if (isCancelled(project)) {
            log.info("취소된 프로젝트의 planning result upsert를 무시합니다: project_id={}", projectId);
            return ignoredPlanningResponse("PROJECT_CANCELLED", project, null, request);
        }
        PlanningSession session = resolvePlanningSession(projectId, request.planningSessionId(), request.planningMode(), request.attemptId());
        if (isStalePlanningAttempt(projectId, session, request.attemptId())) {
            log.warn("stale planning result callback ignored: project_id={} planning_session_id={} callback_attempt_id={} active_attempt_id={} planning_mode={} planning_status={}",
                    projectId,
                    session.getPlanningSessionId(),
                    request.attemptId(),
                    session.getActiveAttemptId(),
                    request.planningMode(),
                    request.planningStatus());
            return ignoredPlanningResponse("STALE_ATTEMPT", project, session, request);
        }
        PlanningStatus planningStatus = parsePlanningStatus(request.planningStatus());
        Map<String, Object> planningArtifacts = copyMap(request.planningArtifacts());
        Map<String, Object> planningSurface = objectMap(planningArtifacts.get("planning_surface"));
        Map<String, Object> detailGapState = resolveDetailGapState(planningArtifacts, planningSurface);
        if (!claimRuntimeCallback(
                projectId,
                "planning_result",
                planningResultIdempotencyKey(projectId, session, planningStatus, request, planningArtifacts),
                Map.of(
                        "planningSessionId", session.getPlanningSessionId().toString(),
                        "planningMode", defaultIfBlank(request.planningMode(), "initial"),
                        "planningStatus", planningStatus.name()
                )
        )) {
            log.info("중복 planning result receipt를 무시합니다: project_id={} planning_session_id={} planning_status={}",
                    projectId, session.getPlanningSessionId(), planningStatus);
            return ignoredPlanningResponse("DUPLICATE_RECEIPT", project, session, request);
        }
        PlanningView existingPlanningView = planningViewRepository.findById(projectId).orElse(null);
        BriefVersion latestBrief = briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId).orElse(null);
        log.info("planning result upsert 수신: project_id={} planning_session_id={} planning_mode={} planning_status={} ready_for_approval={} question_count={} artifact_keys={} ready_to_finalize={} detail_sufficient={} next_slot={}",
                projectId,
                session.getPlanningSessionId(),
                defaultIfBlank(request.planningMode(), "initial"),
                planningStatus,
                request.readyForApproval(),
                request.clarifyingQuestions() != null ? request.clarifyingQuestions().size() : 0,
                planningArtifacts.keySet(),
                booleanTraceValue(planningSurface.get("ready_to_finalize"), planningArtifacts.get("ready_to_finalize")),
                booleanTraceValue(detailGapState.get("is_sufficient"), detailGapState.get("isSufficient")),
                traceObjectValue(detailGapState.getOrDefault("next_slot", detailGapState.get("nextSlot"))));
        if (isDuplicatePlanningResult(project, session, planningStatus, request, planningArtifacts, existingPlanningView, latestBrief)) {
            log.info("중복 planning result upsert를 무시합니다: project_id={} planning_session_id={} planning_status={}",
                    projectId, session.getPlanningSessionId(), planningStatus);
            return ignoredPlanningResponse("DUPLICATE_RESULT", project, session, request);
        }
        session.updatePlanningMode(hasText(request.planningMode()) ? request.planningMode().trim() : "initial");
        session.updateStatus(planningStatus);
        session.updateSummary(trimToNull(request.latestSummary()));
        planningSessionRepository.save(session);

        if (hasText(request.assistantMessage())) {
            String assistantMessageType = request.clarifyingQuestions() != null && !request.clarifyingQuestions().isEmpty()
                    ? "clarifying_question"
                    : "system_summary";
            planningMessageRepository.save(PlanningMessage.create(
                    session.getPlanningSessionId(),
                    projectId,
                    "assistant",
                    assistantMessageType,
                    request.assistantMessage().trim(),
                    buildAssistantMessagePayload(request, assistantMessageType)
            ));
        }

        PlanningView planningView = existingPlanningView != null
                ? existingPlanningView
                : PlanningView.create(projectId, session.getPlanningSessionId());
        planningView.update(
                session.getPlanningSessionId(),
                planningStatus,
                trimToNull(request.latestSummary()),
                safeListOfMaps(request.candidateAngles()),
                safeListOfMaps(request.decisionCards()),
                safeListOfMaps(request.clarifyingQuestions()),
                copyMap(request.canonicalSlotState()),
                planningArtifacts
        );
        planningView.updateActiveAttempt(resolveAttemptId(request.attemptId(), session));
        planningViewRepository.save(planningView);

        BriefVersion briefVersion = upsertBriefVersion(projectId, session, request, planningStatus);
        boolean finalizedPlanning = hasText(request.planningMode())
                && "finalize".equalsIgnoreCase(request.planningMode().trim());
        boolean internallyApprovedFinalBrief = finalizedPlanning
                && (request.readyForApproval() || planningStatus == PlanningStatus.READY_FOR_APPROVAL)
                && approveFinalBriefInternally(project, session, briefVersion);
        if (internallyApprovedFinalBrief) {
            project.updateStatus(ProjectStatus.BRIEF_APPROVED, ProjectCurrentStep.GENERATION);
        } else if (finalizedPlanning && (request.readyForApproval() || planningStatus == PlanningStatus.READY_FOR_APPROVAL)) {
            project.updateStatus(ProjectStatus.BRIEF_REVIEW_READY, ProjectCurrentStep.BRIEF_REVIEW);
        } else {
            project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        }
        BriefView briefView = briefViewRepository.findById(projectId)
                .orElseGet(() -> BriefView.create(projectId));
        briefView.update(briefVersion);
        briefViewRepository.save(briefView);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(briefVersion.getStatus(), null, briefVersion.getPlanningSummary());
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.PLANNING_OPTIONS_READY,
                "planning 결과가 갱신되었습니다.",
                Map.of(
                        "planningSessionId", session.getPlanningSessionId().toString(),
                        "briefVersionId", briefVersion.getBriefVersionId().toString(),
                        "planningStatus", planningStatus.name()
                )
        ));
        recordProjectEventAfterCommit(
                "planning:options_ready",
                project.getUserId(),
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "planning_session_id", session.getPlanningSessionId().toString(),
                        "brief_version_id", briefVersion.getBriefVersionId().toString(),
                        "planning_status", planningStatus.name(),
                        "question_count", request.clarifyingQuestions() != null ? request.clarifyingQuestions().size() : 0,
                        "ready_for_approval", request.readyForApproval()
                )
        );
        logOperationalStageEvent(
                "stage.completed",
                "planning.result.persist",
                projectId,
                null,
                session.getPlanningSessionId().toString(),
                null,
                null,
                null
        );
        if (internallyApprovedFinalBrief) {
            projectEventRepository.save(ProjectEvent.create(
                    projectId,
                    ProjectEventType.BRIEF_APPROVED,
                    "최종 기획안이 내부 승인되었습니다.",
                    Map.of(
                            "briefVersionId", briefVersion.getBriefVersionId().toString(),
                            "approvedBy", "internal",
                            "approvalMode", "auto"
                    )
            ));
            recordProjectEventAfterCommit(
                    "brief:approve",
                    project.getUserId(),
                    projectId,
                    project.getCurrentStep().name(),
                    project.getCategory() != null ? project.getCategory().canonicalName() : null,
                    Map.of(
                            "brief_version_id", briefVersion.getBriefVersionId().toString(),
                            "approval_mode", "auto"
                    )
            );
        }
        log.info("planning result 저장 완료: project_id={} planning_session_id={} planning_status={} brief_version_id={} brief_status={} project_status={} current_step={}",
                projectId,
                session.getPlanningSessionId(),
                planningStatus,
                briefVersion.getBriefVersionId(),
                briefVersion.getStatus(),
                project.getStatus(),
                project.getCurrentStep());
        return PlanningResultPersistenceResponse.applied(
                project.getStatus().name(),
                project.getCurrentStep().name(),
                session.getStatus().name(),
                session.getPlanningSessionId(),
                resolveAttemptId(request.attemptId(), session)
        );
    }

    private PlanningResultPersistenceResponse ignoredPlanningResponse(
            String ignoreReason,
            Project project,
            PlanningSession session,
            PlanningResultUpsertRequest request
    ) {
        return PlanningResultPersistenceResponse.ignored(
                ignoreReason,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                session != null ? session.getStatus().name() : normalizePlanningStatusName(request.planningStatus()),
                session != null ? session.getPlanningSessionId() : request.planningSessionId(),
                session != null ? resolveAttemptId(request.attemptId(), session) : request.attemptId()
        );
    }

    private String normalizePlanningStatusName(String planningStatus) {
        if (!hasText(planningStatus)) {
            return null;
        }
        try {
            return PlanningStatus.valueOf(planningStatus.trim().toUpperCase()).name();
        } catch (IllegalArgumentException ignored) {
            return planningStatus.trim();
        }
    }

    private boolean approveFinalBriefInternally(Project project, PlanningSession session, BriefVersion briefVersion) {
        if (briefVersion.getStatus() == BriefStatus.APPROVED) {
            project.updateActiveBriefVersion(briefVersion.getBriefVersionId());
            return true;
        }
        if (briefVersion.getStatus() != BriefStatus.REVIEW_READY) {
            return false;
        }

        List<BriefVersion> allBriefs = briefVersionRepository.findByProjectIdOrderByVersionNoDesc(project.getProjectId());
        for (BriefVersion candidate : allBriefs) {
            if (candidate.getBriefVersionId().equals(briefVersion.getBriefVersionId())) {
                continue;
            }
            if (candidate.getStatus() == BriefStatus.APPROVED || candidate.getStatus() == BriefStatus.REVIEW_READY) {
                candidate.markSuperseded(briefVersion.getBriefVersionId());
                briefVersionRepository.save(candidate);
            }
        }

        briefVersion.markApproved(project.getUserId());
        briefVersionRepository.save(briefVersion);
        session.updateStatus(PlanningStatus.APPROVED);
        session.updateSummary("최종 기획안이 내부 승인되었습니다. 촬영가이드와 스크립트 생성 단계로 이동할 수 있습니다.");
        planningSessionRepository.save(session);
        project.updateActiveBriefVersion(briefVersion.getBriefVersionId());
        return true;
    }

    private boolean isDuplicatePlanningResult(
            Project project,
            PlanningSession session,
            PlanningStatus planningStatus,
            PlanningResultUpsertRequest request,
            Map<String, Object> planningArtifacts,
            PlanningView existingPlanningView,
            BriefVersion latestBrief
    ) {
        if (existingPlanningView == null || latestBrief == null) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getPlanningSessionId(), session.getPlanningSessionId())) {
            return false;
        }
        if (existingPlanningView.getPlanningStatus() != planningStatus) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getLatestSummary(), trimToNull(request.latestSummary()))) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getCandidateAngles(), safeListOfMaps(request.candidateAngles()))) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getDecisionCards(), safeListOfMaps(request.decisionCards()))) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getClarifyingQuestions(), safeListOfMaps(request.clarifyingQuestions()))) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getCanonicalSlotState(), copyMap(request.canonicalSlotState()))) {
            return false;
        }
        if (!Objects.equals(existingPlanningView.getPlanningArtifacts(), planningArtifacts)) {
            return false;
        }
        if (!isSameBriefResult(session, planningStatus, request, latestBrief)) {
            return false;
        }
        return isSameProjectPlanningState(project, request, planningStatus, latestBrief);
    }

    private boolean isSameBriefResult(
            PlanningSession session,
            PlanningStatus planningStatus,
            PlanningResultUpsertRequest request,
            BriefVersion latestBrief
    ) {
        if (!Objects.equals(latestBrief.getPlanningSessionId(), session.getPlanningSessionId())) {
            return false;
        }
        if (!Objects.equals(latestBrief.getTitle(), defaultIfBlank(request.briefTitle(), "Planning Brief"))) {
            return false;
        }
        if (!Objects.equals(latestBrief.getProjectBrief(), copyMap(request.projectBrief()))) {
            return false;
        }
        if (!Objects.equals(latestBrief.getAdaptationRules(), copyMap(request.adaptationRules()))) {
            return false;
        }
        if (!Objects.equals(latestBrief.getRiskReport(), copyMap(request.riskReport()))) {
            return false;
        }
        if (!Objects.equals(latestBrief.getPlanningSummary(), defaultIfBlank(request.planningSummary(), request.latestSummary()))) {
            return false;
        }
        if (!Objects.equals(latestBrief.getSourceType(), defaultIfBlank(request.sourceType(), "temporal_planning"))) {
            return false;
        }
        BriefStatus expectedStatus = planningStatus == PlanningStatus.READY_FOR_APPROVAL
                ? BriefStatus.REVIEW_READY
                : BriefStatus.DRAFT;
        boolean finalizedAndReady = isFinalizeReady(request, planningStatus);
        if (finalizedAndReady && latestBrief.getStatus() == BriefStatus.APPROVED) {
            return true;
        }
        return latestBrief.getStatus() == expectedStatus;
    }

    private boolean isSameProjectPlanningState(
            Project project,
            PlanningResultUpsertRequest request,
            PlanningStatus planningStatus,
            BriefVersion latestBrief
    ) {
        if (isFinalizeReady(request, planningStatus) && latestBrief.getStatus() == BriefStatus.APPROVED) {
            return project.getStatus() == ProjectStatus.BRIEF_APPROVED
                    && project.getCurrentStep() == ProjectCurrentStep.GENERATION
                    && Objects.equals(project.getActiveBriefVersionId(), latestBrief.getBriefVersionId());
        }
        if (isFinalizeReady(request, planningStatus)) {
            return project.getStatus() == ProjectStatus.BRIEF_REVIEW_READY
                    && project.getCurrentStep() == ProjectCurrentStep.BRIEF_REVIEW;
        }
        return project.getStatus() == ProjectStatus.PLANNING_IN_PROGRESS
                && project.getCurrentStep() == ProjectCurrentStep.PLANNING;
    }

    private boolean isFinalizeReady(PlanningResultUpsertRequest request, PlanningStatus planningStatus) {
        return hasText(request.planningMode())
                && "finalize".equalsIgnoreCase(request.planningMode().trim())
                && (request.readyForApproval() || planningStatus == PlanningStatus.READY_FOR_APPROVAL);
    }

    public GenerationExecutionContextResponse getGenerationExecutionContext(UUID projectId, UUID generationRequestId) {
        projectRetentionGuard.requireAccessible(findProject(projectId));
        GenerationRequest generationRequest = generationRequestRepository.findByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));
        BriefVersion briefVersion = briefVersionRepository.findByBriefVersionIdAndProjectId(
                        generationRequest.getBriefVersionId(),
                        projectId
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "brief version을 찾을 수 없습니다."));
        if (generationRequest.getReferenceAnalysisId() != null
                && generationRequest.getSelectedCreationMode() == com.java.bukae.project.entity.SelectedCreationMode.REFERENCE_TEMPLATE) {
            ReferenceAnalysis referenceAnalysis = referenceAnalysisRepository
                    .findByReferenceAnalysisIdAndUserId(generationRequest.getReferenceAnalysisId(), findProject(projectId).getUserId())
                    .filter(candidate -> candidate.getStatus() == com.java.bukae.project.entity.ReferenceAnalysisStatus.COMPLETED)
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "reference analysis를 찾을 수 없습니다."));
            return referenceGenerationExecutionContextAssembler.assemble(
                    projectId, generationRequestId, generationRequest, briefVersion, referenceAnalysis);
        }
        BenchmarkAnalysis benchmarkAnalysis = resolveGenerationBenchmarkAnalysis(projectId, generationRequest);
        ProductFactSheet factSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "product fact sheet를 찾을 수 없습니다."));
        PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
        ReferenceTemplatePreparation referenceTemplatePreparation = generationRequest.getReferenceTemplatePreparationId() != null
                ? referenceTemplatePreparationRepository.findByPreparationIdAndProjectId(
                        generationRequest.getReferenceTemplatePreparationId(),
                        projectId
                ).orElse(null)
                : null;
        return generationExecutionContextAssembler.assemble(
                projectId,
                generationRequestId,
                generationRequest,
                briefVersion,
                benchmarkAnalysis,
                factSheet,
                planningView,
                referenceTemplatePreparation
        );
    }

    private BenchmarkAnalysis resolveGenerationBenchmarkAnalysis(UUID projectId, GenerationRequest generationRequest) {
        if (generationRequest.getBenchmarkAnalysisId() != null) {
            BenchmarkAnalysis benchmarkAnalysis = benchmarkAnalysisRepository.findById(generationRequest.getBenchmarkAnalysisId())
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
            if (!Objects.equals(benchmarkAnalysis.getProjectId(), projectId)) {
                throw new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다.");
            }
            return benchmarkAnalysis;
        }
        return benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                        projectId,
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
    }

    public ReferenceTemplatePreparationExecutionContextResponse getReferenceTemplatePreparationExecutionContext(
            UUID projectId,
            UUID preparationId
    ) {
        projectRetentionGuard.requireAccessible(findProject(projectId));
        ReferenceTemplatePreparation preparation = referenceTemplatePreparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "레퍼런스 템플릿 준비 요청을 찾을 수 없습니다."));
        BenchmarkAnalysis benchmarkAnalysis = benchmarkAnalysisRepository.findById(preparation.getBenchmarkAnalysisId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
        if (!Objects.equals(benchmarkAnalysis.getProjectId(), projectId)) {
            throw new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다.");
        }
        return new ReferenceTemplatePreparationExecutionContextResponse(
                projectId,
                preparationId,
                preparation.getBenchmarkAnalysisId(),
                resolveReferenceTemplateScriptSourceChoice(preparation.getRequestPayload()),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of()
        );
    }

    private String resolveReferenceTemplateScriptSourceChoice(Map<String, Object> requestPayload) {
        Object value = requestPayload != null ? requestPayload.get("scriptSourceChoice") : null;
        if ("narration".equals(value)) {
            return "narration";
        }
        return "subtitle";
    }

    @Transactional
    public void completeReferenceTemplatePreparation(
            UUID projectId,
            UUID preparationId,
            ReferenceTemplatePreparationCompleteRequest request
    ) {
        lockActiveForProject(projectId);
        Project project = projectRepository.findByIdForUpdate(projectId).orElse(null);
        if (project != null && !projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 reference template preparation 콜백을 무시합니다: project_id={} preparation_id={}",
                    projectId, preparationId);
            return;
        }
        ReferenceTemplatePreparation preparation = referenceTemplatePreparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "레퍼런스 템플릿 준비 요청을 찾을 수 없습니다."));
        if (!claimRuntimeCallback(
                projectId,
                "reference_template_preparation_complete",
                checksum(projectId + ":" + preparationId + ":" + request.toResultPayload()),
                Map.of("preparationId", preparationId.toString())
        )) {
            log.info("중복 reference template preparation 완료 receipt를 무시합니다: project_id={} preparation_id={}",
                    projectId, preparationId);
            return;
        }
        preparation.complete(request.toResultPayload());
        referenceTemplatePreparationRepository.save(preparation);
    }

    @Transactional
    public void completeGeneration(UUID projectId, UUID generationRequestId, GenerationCompleteRequest request) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (!projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 generation 완료 콜백을 무시합니다: project_id={} generation_request_id={}",
                    projectId, generationRequestId);
            return;
        }
        if (project.getStatus() == ProjectStatus.CANCELLED || project.getStatus() == ProjectStatus.FAILED) {
            log.info("종료된 프로젝트의 generation 완료를 무시합니다: project_id={}, generation_request_id={}, status={}",
                    projectId, generationRequestId, project.getStatus());
            return;
        }
        GenerationRequest generationRequest = generationRequestRepository.findForUpdateByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));
        if (generationRequest.getStatus() == GenerationStatus.FAILED
                || generationRequest.getStatus() == GenerationStatus.CANCELLED) {
            log.info("종료 정산된 generation 완료 콜백을 무시합니다: project_id={} generation_request_id={} status={}",
                    projectId, generationRequestId, generationRequest.getStatus());
            return;
        }
        if (!claimRuntimeCallback(
                projectId,
                "generation_complete",
                generationCompleteIdempotencyKey(projectId, generationRequestId, request),
                Map.of(
                        "generationRequestId", generationRequestId.toString(),
                        "artifactVersion", 1
                )
        )) {
            log.info("중복 generation 완료 receipt를 무시합니다: project_id={} generation_request_id={}",
                    projectId, generationRequestId);
            return;
        }
        if (isDuplicateGenerationCompletion(project, generationRequest, generationRequestId)) {
            log.info("중복 generation 완료 콜백을 무시합니다: project_id={} generation_request_id={}",
                    projectId, generationRequestId);
            return;
        }
        if (isStaleGenerationCallback(project, generationRequestId)) {
            log.info("stale generation 완료 콜백을 무시합니다: project_id={} generation_request_id={} status={} current_step={}",
                    projectId, generationRequestId, project.getStatus(), project.getCurrentStep());
            return;
        }

        generationRequest.markCompleted(LocalDateTime.now());
        projectRetentionSnapshotService.captureOnProjectCompletion(project, generationRequest);

        CreditEvent creditSettlement = creditService.commitCredit(generationRequestId);
        if (creditSettlement != null
                && (!Objects.equals(creditSettlement.getCommittedAmount(), creditSettlement.getRequestedAmount())
                || creditSettlement.getReleasedAmount() != 0L)) {
            log.warn("이미 반환된 generation 예약의 완료 콜백을 거부합니다: project_id={} generation_request_id={}",
                    projectId, generationRequestId);
            return;
        }

        Map<String, Object> guideContent = copyMap(request.guideContent());
        String scriptContent = resolveScriptContent(request.scriptContent(), guideContent);

        GeneratedArtifact guideArtifact = GeneratedArtifact.create(
                generationRequestId,
                projectId,
                GeneratedArtifactType.GUIDE_JSON,
                1,
                "projects/" + projectId + "/generations/" + generationRequestId + "/guide.json",
                "/api/v1/projects/" + projectId + "/generations/" + generationRequestId + "/artifacts/GUIDE_JSON",
                checksum(guideContent.toString()),
                Map.of("content", guideContent, "content_type", "application/json")
        );
        generatedArtifactRepository.save(guideArtifact);

        GeneratedArtifact scriptArtifact = GeneratedArtifact.create(
                generationRequestId,
                projectId,
                GeneratedArtifactType.SCRIPT_MD,
                1,
                "projects/" + projectId + "/generations/" + generationRequestId + "/script.md",
                "/api/v1/projects/" + projectId + "/generations/" + generationRequestId + "/artifacts/SCRIPT_MD",
                checksum(scriptContent),
                Map.of("content", scriptContent, "content_type", "text/markdown")
        );
        generatedArtifactRepository.save(scriptArtifact);

        generationRequestRepository.save(generationRequest);

        GenerationView generationView = generationViewRepository.findById(projectId)
                .orElseGet(() -> GenerationView.create(projectId));
        generationView.update(
                generationRequestId,
                GenerationStatus.COMPLETED,
                guideArtifact.getPublicUrl(),
                scriptArtifact.getPublicUrl(),
                buildArtifactManifest(List.of(
                        GeneratedArtifactResponse.from(guideArtifact),
                        GeneratedArtifactResponse.from(scriptArtifact)
                )),
                null
        );
        generationViewRepository.save(generationView);

        project.updateStatus(ProjectStatus.COMPLETED, ProjectCurrentStep.RESULT);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, GenerationStatus.COMPLETED, "guide.json과 script.md 생성이 완료되었습니다.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.GENERATION_COMPLETED,
                "생성이 완료되었습니다.",
                Map.of("generationRequestId", generationRequestId.toString())
        ));
        recordProjectEventAfterCommit(
                "generation:complete",
                project.getUserId(),
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "generation_request_id", generationRequestId.toString(),
                        "artifact_count", 2
                )
        );
        logOperationalStageEvent(
                "stage.completed",
                "generation.result.persist",
                projectId,
                null,
                null,
                generationRequestId.toString(),
                null,
                null
        );
    }

    @Transactional
    public void updateBenchmarkProgress(UUID projectId, UUID benchmarkSubmissionId, Map<String, Object> progressDetail) {
        lockActiveForProject(projectId);
        Project project = projectRepository.findByIdForUpdate(projectId).orElse(null);
        if (project != null && !projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 benchmark progress 콜백을 무시합니다: project_id={} benchmark_submission_id={}",
                    projectId, benchmarkSubmissionId);
            return;
        }
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findForUpdateByBenchmarkSubmissionIdAndProjectId(
                        benchmarkSubmissionId,
                        projectId
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));
        Map<String, Object> progress = new LinkedHashMap<>(progressDetail == null ? Map.of() : progressDetail);
        progress.putIfAbsent("stageTotal", BenchmarkSubmission.BENCHMARK_PROGRESS_STAGE_TOTAL);
        Integer previousPercent = progressPercent(submission.getProgressDetail());
        Integer nextPercent = progressPercent(progress);
        if (previousPercent != null && nextPercent != null && nextPercent < previousPercent) {
            progress.put("percent", previousPercent);
        }
        progress.put("updatedAt", LocalDateTime.now().toString());
        submission.updateProgress(progress);
        benchmarkSubmissionRepository.save(submission);
    }

    private Integer progressPercent(Map<String, Object> progressDetail) {
        if (progressDetail == null) {
            return null;
        }
        Object value = progressDetail.get("percent");
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String text) {
            try {
                return Integer.parseInt(text);
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    @Transactional
    public ProjectFailureRecordResponse recordProjectFailure(UUID projectId, ProjectFailureRecordRequest request) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (!projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 failure 콜백을 무시합니다: project_id={} source={}", projectId, request.source());
            return failureResponse("PROJECT_EXPIRED", projectId, request.benchmarkSubmissionId(), project, null,
                    "NOT_APPLICABLE", 0L);
        }
        if (project.getStatus() == ProjectStatus.CANCELLED || project.getStatus() == ProjectStatus.COMPLETED) {
            log.info("종료된 프로젝트의 failure 콜백을 무시합니다: project_id={} status={}", projectId, project.getStatus());
            UUID benchmarkSubmissionId = "benchmark".equalsIgnoreCase(request.source())
                    ? request.benchmarkSubmissionId()
                    : null;
            return failureResponse("NOOP_TERMINAL", projectId, benchmarkSubmissionId, project, null, "NOT_APPLICABLE", 0L);
        }
        LocalDateTime occurredAt = parseOccurredAt(request.occurredAt());
        String failureSummary = defaultIfBlank(request.failureSummary(), "프로젝트 처리 중 오류가 발생했습니다.");
        String failureCategory = boundedMachineField(request.failureCategory(), "unknown");
        String failureSource = boundedMachineField(request.source(), "project");
        String suggestedAction = defaultIfBlank(request.suggestedAction(), "설정과 입력값을 확인한 뒤 다시 시도해 주세요.");
        String errorCode = boundedMachineField(request.errorCode(), failureCategory);
        String errorMessage = defaultIfBlank(request.errorMessage(), failureSummary);
        String signalName = boundedMachineField(request.signalName(), "");
        String operationName = boundedMachineField(request.operationName(), "");
        String failureStage = boundedMachineField(request.failureStage(), "");
        if ("reference_template_preparation".equalsIgnoreCase(failureSource)) {
            recordReferenceTemplatePreparationFailure(
                    projectId,
                    request,
                    failureCategory,
                    failureSummary,
                    occurredAt,
                    errorCode,
                    errorMessage
            );
            return failureResponse("APPLIED_PREPARATION", projectId, null, project, null, "NOT_APPLICABLE", 0L);
        }
        GenerationRequest requestedGenerationRequest = resolveRequestedGenerationFailureRequest(projectId, request, failureSource);
        UUID requestedBenchmarkSubmissionId = "benchmark".equalsIgnoreCase(failureSource)
                ? request.benchmarkSubmissionId()
                : null;
        BenchmarkSubmission preResolvedBenchmarkSubmission = "benchmark".equalsIgnoreCase(failureSource)
                && request.benchmarkSubmissionId() != null
                ? resolveBenchmarkFailureSubmission(projectId, request)
                : null;
        if (!claimRuntimeCallback(
                projectId,
                "project_failure:v2",
                failureIdempotencyKey(projectId, request, failureSource, failureCategory, errorMessage),
                Map.of(
                        "source", failureSource,
                        "failureCategory", failureCategory,
                        "occurredAt", occurredAt.toString(),
                        "benchmarkSubmissionId", requestedBenchmarkSubmissionId != null
                                ? requestedBenchmarkSubmissionId.toString()
                                : ""
                )
        )) {
            log.info("중복 project failure receipt를 무시합니다: project_id={} source={} failure_category={}",
                    projectId, failureSource, failureCategory);
            return failureResponse(
                    "NOOP_DUPLICATE",
                    projectId,
                    preResolvedBenchmarkSubmission != null
                            ? preResolvedBenchmarkSubmission.getBenchmarkSubmissionId()
                            : requestedBenchmarkSubmissionId,
                    project,
                    preResolvedBenchmarkSubmission,
                    "NOT_APPLICABLE",
                    0L
            );
        }
        PlanningSession failurePlanningSession = null;
        PlanningView failurePlanningView = null;
        GenerationRequest failureGenerationRequest = null;
        GenerationView failureGenerationView = null;
        BenchmarkSubmission failureBenchmarkSubmission = preResolvedBenchmarkSubmission;
        ProjectView failureProjectView = null;
        String benchmarkCreditStatus = "NOT_APPLICABLE";
        long benchmarkReleasedAmount = 0L;

        if ("planning".equalsIgnoreCase(failureSource)) {
            failurePlanningSession = resolvePlanningSession(projectId, request.planningSessionId(), "revise", request.attemptId());
            failurePlanningView = planningViewRepository.findById(projectId).orElse(null);
            if (isStalePlanningAttempt(projectId, failurePlanningSession, request.attemptId())) {
                log.info("stale planning failure callback ignored: project_id={} planning_session_id={} callback_attempt_id={} active_attempt_id={} failure_category={}",
                        projectId,
                        failurePlanningSession.getPlanningSessionId(),
                        request.attemptId(),
                        failurePlanningSession.getActiveAttemptId(),
                        failureCategory);
                return failureResponse("NOOP_STALE", projectId, null, project, null, "NOT_APPLICABLE", 0L);
            }
            if (isDuplicatePlanningFailure(
                    project,
                    failurePlanningSession,
                    failurePlanningView,
                    failureCategory,
                    failureSummary,
                    request.retryable(),
                    suggestedAction,
                    failureSource,
                    occurredAt,
                    errorCode,
                    errorMessage
            )) {
                log.info("중복 planning failure record를 무시합니다: project_id={} planning_session_id={} failure_category={}",
                        projectId, failurePlanningSession.getPlanningSessionId(), failureCategory);
                return failureResponse("NOOP_DUPLICATE", projectId, null, project, null, "NOT_APPLICABLE", 0L);
            }
        }

        if ("generation".equalsIgnoreCase(failureSource)) {
            failureGenerationRequest = requestedGenerationRequest != null
                    ? generationRequestRepository.findForUpdateByGenerationRequestIdAndProjectId(
                            requestedGenerationRequest.getGenerationRequestId(), projectId).orElse(null)
                    : null;
            failureGenerationView = generationViewRepository.findById(projectId).orElse(null);
            failureProjectView = projectViewRepository.findById(projectId).orElse(null);
            UUID generationRequestId = failureGenerationRequest != null
                    ? failureGenerationRequest.getGenerationRequestId()
                    : request.generationRequestId();
            if (generationRequestId == null) {
                log.warn("generation failure callback ignored because generationRequestId is missing: project_id={} failure_category={}",
                        projectId, failureCategory);
                return failureResponse("NOOP_MISSING_TARGET", projectId, null, project, null, "NOT_APPLICABLE", 0L);
            }
            if (generationRequestId != null && isStaleGenerationFailure(project, failureGenerationView, generationRequestId)) {
                log.info("stale generation failure callback ignored: project_id={} generation_request_id={} failure_category={}",
                        projectId, generationRequestId, failureCategory);
                return failureResponse("NOOP_STALE", projectId, null, project, null, "NOT_APPLICABLE", 0L);
            }
            if (isDuplicateGenerationFailure(
                    project,
                    failureGenerationRequest,
                    failureGenerationView,
                    failureProjectView,
                    failureCategory,
                    failureSummary,
                    request.retryable(),
                    suggestedAction,
                    failureSource,
                    occurredAt,
                    errorCode,
                    errorMessage
            )) {
                log.info("중복 generation failure record를 무시합니다: project_id={} generation_request_id={} failure_category={}",
                        projectId, generationRequestId, failureCategory);
                return failureResponse("NOOP_DUPLICATE", projectId, null, project, null, "NOT_APPLICABLE", 0L);
            }
        }

        if ("benchmark".equalsIgnoreCase(failureSource)) {
            if (failureBenchmarkSubmission == null) {
                failureBenchmarkSubmission = resolveBenchmarkFailureSubmission(projectId, request);
            }
            failureProjectView = projectViewRepository.findById(projectId).orElse(null);
            if (isDuplicateBenchmarkFailure(
                    project,
                    failureBenchmarkSubmission,
                    failureProjectView,
                    failureCategory,
                    failureSummary,
                    request.retryable(),
                    suggestedAction,
                    failureSource,
                    occurredAt,
                    errorCode,
                    errorMessage
            )) {
                log.info("중복 benchmark failure record를 무시합니다: project_id={} benchmark_submission_id={} failure_category={}",
                        projectId, failureBenchmarkSubmission.getBenchmarkSubmissionId(), failureCategory);
                return failureResponse(
                        "NOOP_DUPLICATE",
                        projectId,
                        failureBenchmarkSubmission.getBenchmarkSubmissionId(),
                        project,
                        failureBenchmarkSubmission,
                        "NOT_APPLICABLE",
                        0L
                );
            }
        }

        // Keep worker/provider diagnostics internal; project-facing error text is the safe summary.
        project.markFailed(errorCode, failureSummary);
        projectRepository.save(project);

        if ("planning".equalsIgnoreCase(failureSource)) {
            PlanningSession session = failurePlanningSession;
            session.updateStatus(PlanningStatus.FAILED);
            session.updateSummary(failureSummary);
            planningSessionRepository.save(session);

            PlanningView planningView = failurePlanningView != null
                    ? failurePlanningView
                    : PlanningView.create(projectId, session.getPlanningSessionId());
            planningView.updateFailure(
                    session.getPlanningSessionId(),
                    PlanningStatus.FAILED,
                    failureSummary,
                    failureCategory,
                    failureSummary,
                    request.retryable(),
                    suggestedAction,
                    failureSource,
                    occurredAt
            );
            planningView.updateActiveAttempt(resolveAttemptId(request.attemptId(), session));
            planningViewRepository.save(planningView);
        }

        if ("generation".equalsIgnoreCase(failureSource)) {
            GenerationRequest generationRequest = failureGenerationRequest;
            UUID generationRequestId = generationRequest != null ? generationRequest.getGenerationRequestId() : request.generationRequestId();
            if (generationRequest != null) {
                generationRequest.markFailed(errorCode, errorMessage);
                generationRequestRepository.save(generationRequest);
            }
            if (generationRequestId != null) {
                refundCreditIfReserved(generationRequestId);
            }

            GenerationView generationView = failureGenerationView != null
                    ? failureGenerationView
                    : GenerationView.create(projectId);
            generationView.updateFailure(
                    generationRequestId,
                    GenerationStatus.FAILED,
                    failureCategory,
                    failureSummary,
                    request.retryable(),
                    suggestedAction,
                    failureSource,
                    occurredAt,
                    errorMessage
            );
            generationViewRepository.save(generationView);
        }

        if ("benchmark".equalsIgnoreCase(failureSource)) {
            BenchmarkSubmission submission = failureBenchmarkSubmission;
            if (submission != null) {
                submission.markFailed(
                        failureCategory,
                        failureSummary,
                        benchmarkFailureProgress(request, failureCategory, failureSummary, occurredAt)
                );
                benchmarkSubmissionRepository.save(submission);
                Optional<CreditEvent> refunded = Optional.ofNullable(
                        refundCreditIfReserved(submission.getBenchmarkSubmissionId())
                );
                benchmarkCreditStatus = refunded
                        .map(event -> event.getReleasedAmount() > 0 ? "RELEASED" : "ALREADY_SETTLED")
                        .orElse("ABSENT");
                benchmarkReleasedAmount = refunded.map(CreditEvent::getReleasedAmount).orElse(0L);
            }
        }

        ProjectView projectView = failureProjectView != null
                ? failureProjectView
                : projectViewRepository.findById(projectId).orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.updateSummaries(null, "generation".equalsIgnoreCase(failureSource) ? GenerationStatus.FAILED : null, failureSummary);
        projectView.updateFailure(
                failureCategory,
                failureSummary,
                request.retryable(),
                suggestedAction,
                failureSource,
                occurredAt
        );
        projectViewRepository.save(projectView);

        ProjectEventType eventType = switch (failureSource.toLowerCase()) {
            case "benchmark" -> ProjectEventType.BENCHMARK_ANALYSIS_FAILED;
            case "planning" -> ProjectEventType.PLANNING_FAILED;
            case "generation" -> ProjectEventType.GENERATION_FAILED;
            default -> ProjectEventType.PROJECT_FAILED;
        };

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                eventType,
                failureSummary,
                Map.of(
                        "signalName", signalName,
                        "operationName", operationName,
                        "failureStage", failureStage,
                        "failureCategory", failureCategory,
                        "retryable", request.retryable(),
                        "suggestedAction", suggestedAction,
                        "source", failureSource
                )
        ));
        recordProjectEventAfterCommit(
                switch (failureSource.toLowerCase()) {
                    case "benchmark" -> "benchmark:analysis_fail";
                    case "planning" -> "planning:fail";
                    case "generation" -> "generation:fail";
                    default -> "project:fail";
                },
                project.getUserId(),
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "failure_category", failureCategory,
                        "retryable", request.retryable(),
                        "source", failureSource
                )
        );
        logOperationalStageEvent(
                "stage.failed",
                failureSource.toLowerCase() + ".failure.persist",
                projectId,
                failureBenchmarkSubmission != null ? failureBenchmarkSubmission.getBenchmarkSubmissionId().toString() : null,
                failurePlanningSession != null ? failurePlanningSession.getPlanningSessionId().toString() : null,
                failureGenerationRequest != null ? failureGenerationRequest.getGenerationRequestId().toString() : null,
                failureCategory,
                request.retryable()
        );
        if (generationTimeoutMetrics != null) {
            generationTimeoutMetrics.recordAppliedTimeoutAfterCommit(failureSource, failureCategory);
        }
        return failureResponse(
                "APPLIED",
                projectId,
                failureBenchmarkSubmission != null ? failureBenchmarkSubmission.getBenchmarkSubmissionId() : null,
                project,
                failureBenchmarkSubmission,
                benchmarkCreditStatus,
                benchmarkReleasedAmount
        );
    }

    /**
     * A failure callback can arrive after a reservation was never created (for
     * example, validation failed before the credit debit).  That is a valid
     * no-op: the credit ledger owns the absent-safe lookup and keeps the
     * failure projection transaction free of a caught runtime exception.
     * Other credit errors remain fatal so the callback is retried/reviewed
     * instead of being silently accepted.
     */
    private CreditEvent refundCreditIfReserved(UUID referenceId) {
        if (referenceId == null) {
            return null;
        }
        Optional<CreditEvent> released = creditService.refundCreditIfPresent(referenceId);
        return released != null ? released.orElse(null) : null;
    }

    private BenchmarkSubmission resolveBenchmarkFailureSubmission(
            UUID projectId,
            ProjectFailureRecordRequest request
    ) {
        if (request.benchmarkSubmissionId() != null) {
            return benchmarkSubmissionRepository
                    .findForUpdateByBenchmarkSubmissionIdAndProjectId(
                            request.benchmarkSubmissionId(), projectId)
                    .orElseThrow(() -> new IllegalArgumentException(
                            "benchmark submission does not belong to project"));
        }

        List<BenchmarkSubmission> candidates = benchmarkSubmissionRepository
                .findByProjectIdAndStatusOrderBySubmittedAtDesc(
                        projectId, BenchmarkSubmissionStatus.ANALYZING);
        if (candidates == null || candidates.isEmpty()) {
            candidates = benchmarkSubmissionRepository.findLatestByProjectIdForUpdate(projectId)
                    .filter(candidate -> candidate.getStatus() == BenchmarkSubmissionStatus.ANALYZING)
                    .map(List::of)
                    .orElseGet(List::of);
        }
        if (candidates.size() != 1) {
            throw new IllegalArgumentException(
                    "benchmark failure callback requires an unambiguous submission id");
        }
        BenchmarkSubmission candidate = candidates.get(0);
        return benchmarkSubmissionRepository
                .findForUpdateByBenchmarkSubmissionIdAndProjectId(
                        candidate.getBenchmarkSubmissionId(), projectId)
                .orElseThrow(() -> new IllegalArgumentException(
                        "benchmark submission does not belong to project"));
    }

    private ProjectFailureRecordResponse failureResponse(
            String status,
            UUID projectId,
            UUID benchmarkSubmissionId,
            Project project,
            BenchmarkSubmission submission,
            String creditStatus,
            long releasedAmount
    ) {
        return new ProjectFailureRecordResponse(
                status,
                projectId,
                benchmarkSubmissionId,
                project.getStatus().name(),
                submission != null ? submission.getStatus().name() : null,
                creditStatus,
                releasedAmount
        );
    }

    private void recordReferenceTemplatePreparationFailure(
            UUID projectId,
            ProjectFailureRecordRequest request,
            String failureCategory,
            String failureSummary,
            LocalDateTime occurredAt,
            String errorCode,
            String errorMessage
    ) {
        UUID preparationId = request.referenceTemplatePreparationId();
        if (preparationId == null) {
            log.warn("reference template preparation failure callback ignored because preparationId is missing: project_id={} failure_category={}",
                    projectId, failureCategory);
            return;
        }
        ReferenceTemplatePreparation preparation = referenceTemplatePreparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElse(null);
        if (preparation == null) {
            log.warn("reference template preparation failure callback ignored because preparation row is missing: project_id={} preparation_id={} failure_category={}",
                    projectId, preparationId, failureCategory);
            return;
        }
        if (preparation.getStatus() == ReferenceTemplatePreparationStatus.FAILED
                && Objects.equals(preparation.getLastErrorCode(), errorCode)
                && Objects.equals(preparation.getLastErrorMessage(), errorMessage)) {
            log.info("중복 reference template preparation failure record를 무시합니다: project_id={} preparation_id={} failure_category={}",
                    projectId, preparationId, failureCategory);
            return;
        }

        preparation.markFailed(errorCode, errorMessage);
        referenceTemplatePreparationRepository.save(preparation);
        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.PROJECT_FAILED,
                failureSummary,
                Map.of(
                        "signalName", boundedMachineField(request.signalName(), ""),
                        "operationName", boundedMachineField(request.operationName(), ""),
                        "failureStage", boundedMachineField(request.failureStage(), ""),
                        "failureCategory", failureCategory,
                        "retryable", request.retryable(),
                        "suggestedAction", defaultIfBlank(request.suggestedAction(), "처음부터 다시 시도해 주세요."),
                        "source", "reference_template_preparation",
                        "preparationId", preparationId.toString(),
                        "occurredAt", occurredAt.toString()
                )
        ));
    }

    private boolean isDuplicatePlanningFailure(
            Project project,
            PlanningSession session,
            PlanningView planningView,
            String failureCategory,
            String failureSummary,
            boolean retryable,
            String suggestedAction,
            String failureSource,
            LocalDateTime occurredAt,
            String errorCode,
            String errorMessage
    ) {
        if (planningView == null || project.getStatus() != ProjectStatus.FAILED) {
            return false;
        }
        return Objects.equals(project.getLastErrorCode(), errorCode)
                && Objects.equals(project.getLastErrorMessage(), failureSummary)
                && Objects.equals(planningView.getPlanningSessionId(), session.getPlanningSessionId())
                && planningView.getPlanningStatus() == PlanningStatus.FAILED
                && Objects.equals(planningView.getLatestSummary(), failureSummary)
                && Objects.equals(planningView.getFailureCategory(), failureCategory)
                && Objects.equals(planningView.getFailureSummary(), failureSummary)
                && Objects.equals(planningView.getFailureRetryable(), retryable)
                && Objects.equals(planningView.getFailureSuggestedAction(), suggestedAction)
                && Objects.equals(planningView.getFailureSource(), failureSource)
                && Objects.equals(planningView.getFailureOccurredAt(), occurredAt);
    }

    private boolean isDuplicateGenerationFailure(
            Project project,
            GenerationRequest generationRequest,
            GenerationView generationView,
            ProjectView projectView,
            String failureCategory,
            String failureSummary,
            boolean retryable,
            String suggestedAction,
            String failureSource,
            LocalDateTime occurredAt,
            String errorCode,
            String errorMessage
    ) {
        if (generationRequest == null
                || generationView == null
                || generationRequest.getStatus() != GenerationStatus.FAILED
                || generationView.getGenerationStatus() != GenerationStatus.FAILED
                || !Objects.equals(generationView.getGenerationRequestId(), generationRequest.getGenerationRequestId())) {
            return false;
        }
        return isDuplicateProjectFailure(
                project,
                projectView,
                failureCategory,
                failureSummary,
                retryable,
                suggestedAction,
                failureSource,
                occurredAt,
                errorCode,
                errorMessage
        )
                && Objects.equals(generationRequest.getLastErrorCode(), errorCode)
                && Objects.equals(generationRequest.getLastErrorMessage(), errorMessage)
                && Objects.equals(generationView.getFailureCategory(), failureCategory)
                && Objects.equals(generationView.getFailureSummary(), failureSummary)
                && Objects.equals(generationView.getFailureRetryable(), retryable)
                && Objects.equals(generationView.getFailureSuggestedAction(), suggestedAction)
                && Objects.equals(generationView.getFailureSource(), failureSource)
                && Objects.equals(generationView.getFailureOccurredAt(), occurredAt)
                && Objects.equals(generationView.getLastErrorMessage(), errorMessage);
    }

    private boolean isDuplicateBenchmarkFailure(
            Project project,
            BenchmarkSubmission submission,
            ProjectView projectView,
            String failureCategory,
            String failureSummary,
            boolean retryable,
            String suggestedAction,
            String failureSource,
            LocalDateTime occurredAt,
            String errorCode,
            String errorMessage
    ) {
        if (submission == null || submission.getStatus() != BenchmarkSubmissionStatus.FAILED) {
            return false;
        }
        return isDuplicateProjectFailure(
                project,
                projectView,
                failureCategory,
                failureSummary,
                retryable,
                suggestedAction,
                failureSource,
                occurredAt,
                errorCode,
                errorMessage
        )
                && Objects.equals(submission.getFailureCategory(), failureCategory)
                && Objects.equals(submission.getFailureSummary(), failureSummary);
    }

    private boolean isDuplicateProjectFailure(
            Project project,
            ProjectView projectView,
            String failureCategory,
            String failureSummary,
            boolean retryable,
            String suggestedAction,
            String failureSource,
            LocalDateTime occurredAt,
            String errorCode,
            String errorMessage
    ) {
        if (projectView == null || project.getStatus() != ProjectStatus.FAILED) {
            return false;
        }
        return Objects.equals(project.getLastErrorCode(), errorCode)
                && Objects.equals(project.getLastErrorMessage(), failureSummary)
                && projectView.getStatus() == ProjectStatus.FAILED
                && Objects.equals(projectView.getLastFailureCategory(), failureCategory)
                && Objects.equals(projectView.getLastFailureSummary(), failureSummary)
                && Objects.equals(projectView.getLastFailureRetryable(), retryable)
                && Objects.equals(projectView.getLastFailureSuggestedAction(), suggestedAction)
                && Objects.equals(projectView.getLastFailureSource(), failureSource)
                && Objects.equals(projectView.getLastFailureOccurredAt(), occurredAt);
    }

    private boolean claimRuntimeCallback(
            UUID projectId,
            String callbackType,
            String idempotencyKey,
            Map<String, Object> metadata
    ) {
        if (callbackReceiptRepository.existsByIdempotencyKey(idempotencyKey)) {
            return false;
        }
        try {
            callbackReceiptRepository.saveAndFlush(ProjectRuntimeCallbackReceipt.received(
                    projectId,
                    callbackType,
                    idempotencyKey,
                    checksumCanonical(metadata),
                    metadata
            ));
            return true;
        } catch (DataIntegrityViolationException duplicate) {
            return false;
        }
    }

    private String benchmarkCompleteIdempotencyKey(UUID projectId, BenchmarkAnalysisCompleteRequest request) {
        return callbackKey(
                "benchmark_complete",
                projectId.toString(),
                request.benchmarkSubmissionId().toString(),
                defaultIfBlank(request.analysisVersion(), DEFAULT_BENCHMARK_ANALYSIS_VERSION)
        );
    }

    private String planningResultIdempotencyKey(
            UUID projectId,
            PlanningSession session,
            PlanningStatus planningStatus,
            PlanningResultUpsertRequest request,
            Map<String, Object> planningArtifacts
    ) {
        return callbackKey(
                "planning_result",
                projectId.toString(),
                session.getPlanningSessionId().toString(),
                request.attemptId() != null ? request.attemptId().toString() : "",
                defaultIfBlank(request.planningMode(), "initial"),
                planningStatus.name(),
                checksumCanonical(planningArtifacts),
                checksumCanonical(request.canonicalSlotState()),
                checksumCanonical(request.clarifyingQuestions())
        );
    }

    private String generationCompleteIdempotencyKey(
            UUID projectId,
            UUID generationRequestId,
            GenerationCompleteRequest request
    ) {
        return callbackKey(
                "generation_complete",
                projectId.toString(),
                generationRequestId.toString(),
                checksumCanonical(request.guideContent()),
                checksum(defaultIfBlank(request.scriptContent(), ""))
        );
    }

    private String failureIdempotencyKey(
            UUID projectId,
            ProjectFailureRecordRequest request,
            String failureSource,
            String failureCategory,
            String errorMessage
    ) {
        return callbackKey(
                "project_failure:v2",
                projectId.toString(),
                failureSource,
                "benchmark".equalsIgnoreCase(failureSource) && request.benchmarkSubmissionId() != null
                        ? request.benchmarkSubmissionId().toString()
                        : "",
                boundedMachineField(request.signalName(), ""),
                boundedMachineField(request.operationName(), ""),
                request.planningSessionId() != null ? request.planningSessionId().toString() : "",
                request.attemptId() != null ? request.attemptId().toString() : "",
                request.generationRequestId() != null ? request.generationRequestId().toString() : "",
                failureCategory,
                checksum(defaultIfBlank(errorMessage, "")).substring(0, 32)
        );
    }

    private GenerationRequest resolveRequestedGenerationFailureRequest(
            UUID projectId,
            ProjectFailureRecordRequest request,
            String failureSource
    ) {
        if (!"generation".equalsIgnoreCase(failureSource) || request.generationRequestId() == null) {
            return null;
        }
        return generationRequestRepository.findByGenerationRequestIdAndProjectId(request.generationRequestId(), projectId)
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.NOT_FOUND,
                        "generation failure 대상 generation request를 찾을 수 없습니다."
                ));
    }

    private String callbackKey(String callbackType, String... parts) {
        return callbackType + ":" + checksum(String.join("|", parts)).substring(0, 32);
    }

    private Map<String, Object> benchmarkFailureProgress(
            ProjectFailureRecordRequest request,
            String failureCategory,
            String failureSummary,
            LocalDateTime occurredAt
    ) {
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("stage", boundedMachineField(request.failureStage(), "benchmark_analysis"));
        progress.put("stageLabel", "벤치마크 분석 중 오류가 발생했습니다.");
        progress.put("stageIndex", 0);
        progress.put("stageTotal", BenchmarkSubmission.BENCHMARK_PROGRESS_STAGE_TOTAL);
        progress.put("percent", 0);
        progress.put("failureCategory", failureCategory);
        progress.put("userMessage", failureSummary);
        progress.put("updatedAt", occurredAt.toString());
        return progress;
    }

    private Project findProject(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }

    private Project findProjectForUpdateWithActiveOwner(UUID projectId) {
        lockActiveForProject(projectId);
        return projectRepository.findByIdForUpdate(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }

    private void lockActiveForProject(UUID projectId) {
        UUID userId = projectRepository.findUserIdByProjectId(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        lifecycleFence.lockActive(userId);
    }

    private void recordProjectEventAfterCommit(
            String eventName,
            UUID userId,
            UUID projectId,
            String workflowStep,
            String category,
            Map<String, Object> properties
    ) {
        productEventRecorder.recordProjectEventAfterCommit(
                eventName, userId, projectId, workflowStep, category, properties);
    }

    private boolean isCancelled(Project project) {
        return project.getStatus() == ProjectStatus.CANCELLED;
    }

    private boolean isDuplicateBenchmarkCompletion(Project project, BenchmarkSubmission submission) {
        if (submission.getStatus() != BenchmarkSubmissionStatus.COMPLETED
                || project.getStatus() != ProjectStatus.INTAKE_READY
                || project.getCurrentStep() != ProjectCurrentStep.INTAKE_FORM) {
            return false;
        }
        return benchmarkAnalysisRepository
                .findTopByProjectIdAndBenchmarkSubmissionIdAndStatusOrderByCompletedAtDesc(
                        project.getProjectId(),
                        submission.getBenchmarkSubmissionId(),
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .isPresent();
    }

    private boolean isDuplicateGenerationCompletion(
            Project project,
            GenerationRequest generationRequest,
            UUID generationRequestId
    ) {
        if (generationRequest.getStatus() != GenerationStatus.COMPLETED
                || project.getStatus() != ProjectStatus.COMPLETED
                || project.getCurrentStep() != ProjectCurrentStep.RESULT) {
            return false;
        }

        GenerationView generationView = generationViewRepository.findById(project.getProjectId()).orElse(null);
        if (generationView == null
                || generationView.getGenerationStatus() != GenerationStatus.COMPLETED
                || !Objects.equals(generationView.getGenerationRequestId(), generationRequestId)) {
            return false;
        }

        boolean hasGuide = generatedArtifactRepository
                .findByGenerationRequestIdAndProjectIdAndArtifactType(
                        generationRequestId,
                        project.getProjectId(),
                        GeneratedArtifactType.GUIDE_JSON
                )
                .isPresent();
        boolean hasScript = generatedArtifactRepository
                .findByGenerationRequestIdAndProjectIdAndArtifactType(
                        generationRequestId,
                        project.getProjectId(),
                        GeneratedArtifactType.SCRIPT_MD
                )
                .isPresent();
        return hasGuide && hasScript;
    }

    private UUID resolveAttemptId(UUID callbackAttemptId, PlanningSession session) {
        if (callbackAttemptId != null) {
            return callbackAttemptId;
        }
        return session.getActiveAttemptId();
    }

    private boolean isStalePlanningAttempt(UUID projectId, PlanningSession session, UUID callbackAttemptId) {
        if (callbackAttemptId == null) {
            log.warn("planning callback arrived without attempt id: project_id={} planning_session_id={} active_attempt_id={}",
                    projectId, session.getPlanningSessionId(), session.getActiveAttemptId());
            return session.getActiveAttemptId() != null;
        }
        if (session.getActiveAttemptId() == null) {
            return false;
        }
        return !Objects.equals(session.getActiveAttemptId(), callbackAttemptId);
    }

    private boolean isStaleGenerationCallback(Project project, UUID generationRequestId) {
        if (project.getStatus() != ProjectStatus.GENERATION_IN_PROGRESS
                || project.getCurrentStep() != ProjectCurrentStep.GENERATION) {
            return true;
        }
        GenerationView generationView = generationViewRepository.findById(project.getProjectId()).orElse(null);
        return generationView != null
                && generationView.getGenerationRequestId() != null
                && !Objects.equals(generationView.getGenerationRequestId(), generationRequestId);
    }

    private boolean isStaleGenerationFailure(Project project, GenerationView generationView, UUID generationRequestId) {
        if (generationView == null || generationView.getGenerationRequestId() == null) {
            return false;
        }
        if (!Objects.equals(generationView.getGenerationRequestId(), generationRequestId)) {
            return true;
        }
        return project.getStatus() != ProjectStatus.GENERATION_IN_PROGRESS
                && project.getStatus() != ProjectStatus.FAILED;
    }

    private PlanningSession resolvePlanningSession(UUID projectId, UUID requestedSessionId, String planningMode, UUID attemptId) {
        if (requestedSessionId != null) {
            return planningSessionRepository.findByPlanningSessionIdAndProjectId(requestedSessionId, projectId)
                    .orElseThrow(() -> new BusinessException(
                            ErrorCode.INVALID_INPUT_VALUE,
                            "planning session이 프로젝트에 속하지 않습니다."
                    ));
        }
        return planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseGet(() -> {
                    PlanningSession session = PlanningSession.create(projectId, defaultIfBlank(planningMode, "initial"));
                    if (attemptId != null) {
                        session.startAttempt(attemptId, session.getStatus(), session.getPlanningMode(), session.getLatestSummary());
                    }
                    return planningSessionRepository.save(session);
                });
    }

    private BriefVersion upsertBriefVersion(
            UUID projectId,
            PlanningSession session,
            PlanningResultUpsertRequest request,
            PlanningStatus planningStatus
    ) {
        BriefStatus briefStatus = planningStatus == PlanningStatus.READY_FOR_APPROVAL
                ? BriefStatus.REVIEW_READY
                : BriefStatus.DRAFT;

        BriefVersion latest = briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElse(null);

        if (latest != null && latest.getStatus() != BriefStatus.APPROVED && latest.getStatus() != BriefStatus.SUPERSEDED) {
            latest.updateDraft(
                    session.getPlanningSessionId(),
                    briefStatus,
                    defaultIfBlank(request.briefTitle(), "Planning Brief"),
                    copyMap(request.projectBrief()),
                    copyMap(request.adaptationRules()),
                    copyMap(request.riskReport()),
                    defaultIfBlank(request.planningSummary(), request.latestSummary()),
                    defaultIfBlank(request.sourceType(), "temporal_planning")
            );
            return briefVersionRepository.save(latest);
        }

        int nextVersionNo = latest != null ? latest.getVersionNo() + 1 : 1;
        BriefVersion briefVersion = BriefVersion.create(
                projectId,
                session.getPlanningSessionId(),
                nextVersionNo,
                briefStatus,
                defaultIfBlank(request.sourceType(), "temporal_planning"),
                defaultIfBlank(request.briefTitle(), "Planning Brief"),
                copyMap(request.projectBrief()),
                copyMap(request.adaptationRules()),
                copyMap(request.riskReport()),
                defaultIfBlank(request.planningSummary(), request.latestSummary())
        );
        return briefVersionRepository.save(briefVersion);
    }

    private ContentCategory parseCategoryOrNull(String rawCategory) {
        if (!hasText(rawCategory)) {
            return null;
        }
        try {
            return ContentCategory.fromRaw(rawCategory);
        } catch (Exception ignored) {
            return null;
        }
    }

    private PlanningStatus parsePlanningStatus(String rawStatus) {
        if (!hasText(rawStatus)) {
            return PlanningStatus.WAITING_FOR_USER;
        }
        try {
            return PlanningStatus.valueOf(rawStatus.trim().toUpperCase());
        } catch (Exception ignored) {
            return PlanningStatus.WAITING_FOR_USER;
        }
    }

    private Map<String, Object> copyMap(Map<String, Object> payload) {
        return payload == null ? Map.of() : new LinkedHashMap<>(payload);
    }

    private Map<String, Object> sanitizedBenchmarkAnalysisRawPayload(Map<String, Object> rawPayload) {
        Map<String, Object> sanitized = copyMap(rawPayload);
        for (String key : BENCHMARK_RAW_PAYLOAD_STRIP_KEYS) {
            sanitized.remove(key);
        }
        return sanitized;
    }

    private CreditEvent settleAnalysisCredit(
            UUID userId,
            BenchmarkSubmission submission,
            Map<String, Object> rawPayload
    ) {
        Double durationSec = benchmarkDurationSec(rawPayload);
        CreditTier tier = creditCostPolicy.tierForDurationSec(durationSec);
        if (tier == null) {
            tier = CreditTier.THREE_MINUTE;
        }
        long actualCost = creditCostPolicy.analysisCost(tier);
        submission.updateCreditSettlement(durationSec, tier.name(), actualCost);
        return creditService.settleCredit(submission.getBenchmarkSubmissionId(), actualCost);
    }

    private Double benchmarkDurationSec(Map<String, Object> rawPayload) {
        Double explicit = doubleValue(
                firstText(
                        nestedValue(rawPayload, "normalized_analysis_tabs", "source", "metadata", "duration_sec"),
                        nestedValue(rawPayload, "scene_pacing_metrics", "duration_sec")
                )
        );
        if (explicit != null && explicit > 0) {
            return explicit;
        }
        double sum = 0.0;
        for (Map<String, Object> scene : benchmarkSceneMaps(rawPayload)) {
            Double duration = doubleValue(firstText(scene.get("duration_sec"), scene.get("durationSec")));
            if (duration != null && duration > 0) {
                sum += duration;
            }
        }
        return sum > 0 ? sum : null;
    }

    private List<Map<String, Object>> benchmarkSceneMaps(Map<String, Object> rawPayload) {
        Map<String, Object> tabs = objectMap(rawPayload.get("normalized_analysis_tabs"));
        Map<String, Object> timeline = objectMap(tabs.get("timeline"));
        List<Map<String, Object>> normalizedScenes = safeObjectMapList(timeline.get("scenes"));
        if (!normalizedScenes.isEmpty()) {
            return normalizedScenes;
        }
        Map<String, Object> aggregate = objectMap(rawPayload.get("aggregate"));
        return safeObjectMapList(aggregate.get("scenes"));
    }

    private Object nestedValue(Map<String, Object> root, String... keys) {
        Object current = root;
        for (String key : keys) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(key);
        }
        return current;
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            if (value == null) {
                continue;
            }
            String text = value.toString().trim();
            if (!text.isEmpty()) {
                return text;
            }
        }
        return null;
    }

    private Double doubleValue(String value) {
        if (!hasText(value)) {
            return null;
        }
        try {
            return Double.parseDouble(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void persistTranscriptUnitTrace(BenchmarkAnalysis analysis, Map<String, Object> tracePayload) {
        if (tracePayload.isEmpty()) {
            return;
        }
        BenchmarkTranscriptUnitTrace trace = BenchmarkTranscriptUnitTrace.builder()
                .benchmarkTranscriptUnitTraceId(UUID.randomUUID())
                .benchmarkAnalysisId(analysis.getBenchmarkAnalysisId())
                .projectId(analysis.getProjectId())
                .benchmarkSubmissionId(analysis.getBenchmarkSubmissionId())
                .traceVersion(trimToNull(stringValue(tracePayload.get("version"), "")))
                .route(trimToNull(stringValue(tracePayload.get("route"), "")))
                .primaryField(trimToNull(stringValue(tracePayload.get("primary_field"), "")))
                .rawUnits(copyMap(objectMap(tracePayload.get("raw_units"))))
                .sentenceUnits(copyMap(objectMap(tracePayload.get("sentence_units"))))
                .sceneAssignments(safeObjectMapList(tracePayload.get("scene_assignments")))
                .unassignedSentences(safeObjectMapList(tracePayload.get("unassigned_sentences")))
                .retryInputs(safeObjectMapList(tracePayload.get("retry_inputs")))
                .retryOutputs(safeObjectMapList(tracePayload.get("retry_outputs")))
                .build();
        benchmarkTranscriptUnitTraceRepository.save(trace);
    }

    private Map<String, Object> buildAssistantMessagePayload(
            PlanningResultUpsertRequest request,
            String assistantMessageType
    ) {
        if (!"clarifying_question".equals(assistantMessageType)
                || request.clarifyingQuestions() == null
                || request.clarifyingQuestions().isEmpty()) {
            return null;
        }
        Map<String, Object> question = copyMap(request.clarifyingQuestions().get(0));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("event_type", resolveClarifyingQuestionEventType(request));
        payload.put("planning_mode", defaultIfBlank(request.planningMode(), "initial"));
        payload.put("question_scope", request.clarifyingQuestions().size() > 1 ? "batch" : "single");
        payload.put("question_count", request.clarifyingQuestions().size());
        payload.put("question", question);
        payload.put("question_id", traceObjectValue(
                question.getOrDefault("questionId", question.get("question_id"))
        ));
        payload.put("slot_key", traceObjectValue(
                question.getOrDefault("slotKey", question.getOrDefault("slot_key", question.get("slot")))
        ));
        payload.put("question_ids", request.clarifyingQuestions().stream()
                .map(item -> traceObjectValue(item.getOrDefault("questionId", item.get("question_id"))))
                .filter(this::hasText)
                .toList());
        return payload;
    }

    private String resolveClarifyingQuestionEventType(PlanningResultUpsertRequest request) {
        String planningMode = defaultIfBlank(request.planningMode(), "initial");
        if ("pt1_fast".equalsIgnoreCase(planningMode.trim())) {
            return "pt1_question_batch";
        }
        if ("revise".equalsIgnoreCase(planningMode.trim())
                || "detail_interview".equalsIgnoreCase(planningMode.trim())) {
            return "pt2_question";
        }
        return "planning_question";
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return Map.of();
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : rawMap.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private String resolveScriptContent(String requestedScriptContent, Map<String, Object> guideContent) {
        if (hasText(requestedScriptContent)) {
            return requestedScriptContent.trim();
        }
        String guideMarkdown = stringValue(guideContent.get("script_markdown"), "");
        if (hasText(guideMarkdown)) {
            log.warn(
                    "generation scriptContent 누락, guideContent.script_markdown으로 복구합니다: guide_keys={}",
                    guideContent.keySet()
            );
            return guideMarkdown;
        }
        Map<String, Object> scriptPayload = objectMap(guideContent.get("script_payload"));
        String markdownTable = stringValue(scriptPayload.get("markdown_table"), "");
        if (hasText(markdownTable)) {
            log.warn(
                    "generation scriptContent 누락, guideContent.script_payload.markdown_table로 복구합니다: guide_keys={} script_payload_keys={}",
                    guideContent.keySet(),
                    scriptPayload.keySet()
            );
            return markdownTable;
        }
        return "";
    }

    private Map<String, Object> resolveDetailGapState(
            Map<String, Object> planningArtifacts,
            Map<String, Object> planningSurface
    ) {
        Map<String, Object> surfaceGap = objectMap(planningSurface.get("detail_gap_state"));
        if (!surfaceGap.isEmpty()) {
            return surfaceGap;
        }
        surfaceGap = objectMap(planningSurface.get("detailGapState"));
        if (!surfaceGap.isEmpty()) {
            return surfaceGap;
        }
        Map<String, Object> artifactGap = objectMap(planningArtifacts.get("detail_gap_state"));
        if (!artifactGap.isEmpty()) {
            return artifactGap;
        }
        return objectMap(planningArtifacts.get("detailGapState"));
    }

    private boolean booleanTraceValue(Object... values) {
        for (Object value : values) {
            if (value instanceof Boolean boolValue) {
                return boolValue;
            }
            if (value instanceof String stringValue && !stringValue.isBlank()) {
                return Boolean.parseBoolean(stringValue.trim());
            }
        }
        return false;
    }

    private String traceObjectValue(Object value) {
        if (value == null) {
            return "";
        }
        String normalized = value.toString().trim();
        return normalized.length() > 120 ? normalized.substring(0, 120) + "..." : normalized;
    }

    private List<String> safeStringList(List<String> values) {
        return values == null ? List.of() : values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private List<Map<String, Object>> safeListOfMaps(List<Map<String, Object>> values) {
        return values == null ? List.of() : values.stream()
                .map(value -> value == null ? Map.<String, Object>of() : new LinkedHashMap<>(value))
                .toList();
    }

    private List<Map<String, Object>> safeObjectMapList(Object value) {
        if (!(value instanceof List<?> rawList)) {
            return List.of();
        }
        return rawList.stream()
                .map(this::objectMap)
                .toList();
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private String defaultIfBlank(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
    }

    private String boundedMachineField(String value, String fallback) {
        String normalized = defaultIfBlank(value, fallback);
        if (normalized.codePointCount(0, normalized.length()) <= 100) {
            return normalized;
        }
        int end = normalized.offsetByCodePoints(0, 100);
        return normalized.substring(0, end);
    }

    private void logOperationalStageEvent(
            String event,
            String stage,
            UUID projectId,
            String benchmarkSubmissionId,
            String planningSessionId,
            String generationRequestId,
            String failureCategory,
            Boolean retryable
    ) {
        String status = event != null && event.startsWith("stage.") ? event.substring("stage.".length()) : event;
        String message = "operational stage event: event={} stage={} status={} project_id={} "
                + "benchmark_submission_id={} planning_session_id={} generation_request_id={} "
                + "failure_category={} retryable={}";
        if ("stage.failed".equals(event)) {
            log.warn(
                    message,
                    event,
                    stage,
                    status,
                    projectId,
                    benchmarkSubmissionId,
                    planningSessionId,
                    generationRequestId,
                    failureCategory,
                    retryable
            );
            return;
        }
        log.info(
                message,
                event,
                stage,
                status,
                projectId,
                benchmarkSubmissionId,
                planningSessionId,
                generationRequestId,
                failureCategory,
                retryable
        );
    }

    private LocalDateTime parseOccurredAt(String rawOccurredAt) {
        if (!hasText(rawOccurredAt)) {
            return LocalDateTime.now();
        }
        try {
            return OffsetDateTime.parse(rawOccurredAt.trim()).toLocalDateTime();
        } catch (DateTimeParseException ignored) {
            try {
                return LocalDateTime.parse(rawOccurredAt.trim().replace("Z", ""));
            } catch (DateTimeParseException ignoredAgain) {
                return LocalDateTime.now();
            }
        }
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private String stringValue(Object value, String fallback) {
        if (value == null) {
            return fallback;
        }
        String normalized = value.toString().trim();
        return normalized.isBlank() ? fallback : normalized;
    }

    private List<Map<String, Object>> buildArtifactManifest(List<GeneratedArtifactResponse> artifacts) {
        return artifacts.stream()
                .map(artifact -> {
                    Map<String, Object> manifest = new LinkedHashMap<>();
                    manifest.put("artifact_type", artifact.artifactType());
                    manifest.put("artifact_version", artifact.artifactVersion());
                    manifest.put("public_url", artifact.publicUrl() != null ? artifact.publicUrl() : "");
                    manifest.put("storage_key", artifact.storageKey());
                    manifest.put("content_checksum", artifact.contentChecksum());
                    manifest.put("content_type", stringValue(
                            artifact.metadata() != null ? artifact.metadata().get("content_type") : null,
                            ""
                    ));
                    return manifest;
                })
                .toList();
    }

    private String checksumCanonical(Object value) {
        try {
            return checksum(CANONICAL_OBJECT_MAPPER.writeValueAsString(value));
        } catch (Exception exception) {
            return checksum(String.valueOf(value));
        }
    }

    private String checksum(String raw) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(raw.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder();
            for (byte value : bytes) {
                builder.append(String.format("%02x", value));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new BusinessException(ErrorCode.SYSTEM_ERROR, "체크섬 계산 중 오류가 발생했습니다.");
        }
    }

}
