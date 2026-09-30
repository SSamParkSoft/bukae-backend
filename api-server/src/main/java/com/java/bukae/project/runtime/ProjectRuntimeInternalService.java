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
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.GenerationRequest;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.PlanningSession;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.PlanningView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt;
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
import com.java.bukae.project.service.ProjectRetentionSnapshotService;
import com.java.bukae.project.service.ProjectRetentionGuard;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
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
    private final PlanningSessionRepository planningSessionRepository;
    private final PlanningViewRepository planningViewRepository;
    private final GenerationRequestRepository generationRequestRepository;
    private final GenerationViewRepository generationViewRepository;
    private final ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    private final ProductEventRecorder productEventRecorder;
    private final PlanAccessService planAccessService;
    private final AccountLifecycleFence lifecycleFence;
    private final ProjectRetentionGuard projectRetentionGuard;
    @Autowired(required = false)
    private GenerationTimeoutMetrics generationTimeoutMetrics;

    /** Terminal cleanup only; legacy execution contexts and success callbacks stay closed. */
    @Transactional
    public void retireProjectExecution(UUID projectId) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (project.getStatus() != ProjectStatus.COMPLETED
                && project.getStatus() != ProjectStatus.CANCELLED
                && project.getStatus() != ProjectStatus.FAILED) {
            project.markFailed("PROJECT_EXECUTION_RETIRED", "기존 프로젝트 실행 기능이 종료되었습니다.");
            projectRepository.save(project);
            ProjectView view = projectViewRepository.findById(projectId).orElseGet(() -> ProjectView.from(project));
            view.syncFromProject(project);
            projectViewRepository.save(view);
        }
        generationRequestRepository.findLatestByProjectIdForUpdate(projectId)
                .filter(item -> item.getStatus() != GenerationStatus.COMPLETED
                        && item.getStatus() != GenerationStatus.FAILED && item.getStatus() != GenerationStatus.CANCELLED)
                .ifPresent(item -> item.markFailed("PROJECT_EXECUTION_RETIRED", "기존 프로젝트 실행 기능이 종료되었습니다."));
        planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(item -> item.getStatus() != PlanningStatus.APPROVED
                        && item.getStatus() != PlanningStatus.READY_FOR_APPROVAL
                        && item.getStatus() != PlanningStatus.FAILED && item.getStatus() != PlanningStatus.CANCELLED)
                .ifPresent(item -> item.updateStatus(PlanningStatus.FAILED));
        referenceTemplatePreparationRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(item -> item.getStatus() == ReferenceTemplatePreparationStatus.QUEUED
                        || item.getStatus() == ReferenceTemplatePreparationStatus.PREPARING)
                .ifPresent(item -> item.markFailed("PROJECT_EXECUTION_RETIRED", "기존 프로젝트 실행 기능이 종료되었습니다."));
    }

    public BenchmarkExecutionContextResponse getBenchmarkExecutionContext(UUID projectId) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public void completeBenchmarkAnalysis(UUID projectId, BenchmarkAnalysisCompleteRequest request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public PlanningExecutionContextResponse getPlanningExecutionContext(UUID projectId) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public PlanningResultPersistenceResponse upsertPlanningResult(UUID projectId, PlanningResultUpsertRequest request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    public GenerationExecutionContextResponse getGenerationExecutionContext(UUID projectId, UUID generationRequestId) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    public ReferenceTemplatePreparationExecutionContextResponse getReferenceTemplatePreparationExecutionContext(
            UUID projectId,
            UUID preparationId
    ) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public void completeReferenceTemplatePreparation(
            UUID projectId,
            UUID preparationId,
            ReferenceTemplatePreparationCompleteRequest request
    ) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public void completeGeneration(UUID projectId, UUID generationRequestId, GenerationCompleteRequest request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public void updateBenchmarkProgress(UUID projectId, UUID benchmarkSubmissionId, Map<String, Object> progressDetail) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Transactional
    public ProjectFailureRecordResponse recordProjectFailure(UUID projectId, ProjectFailureRecordRequest request) {
        Project project = findProjectForUpdateWithActiveOwner(projectId);
        if (!projectRetentionGuard.allowRuntimeWrite(project)) {
            log.info("만료 프로젝트의 failure 콜백을 무시합니다: project_id={} source={}", projectId, request.source());
            return failureResponse("PROJECT_EXPIRED", projectId, request.benchmarkSubmissionId(), project, null);
        }
        if (project.getStatus() == ProjectStatus.CANCELLED || project.getStatus() == ProjectStatus.COMPLETED) {
            log.info("종료된 프로젝트의 failure 콜백을 무시합니다: project_id={} status={}", projectId, project.getStatus());
            UUID benchmarkSubmissionId = "benchmark".equalsIgnoreCase(request.source())
                    ? request.benchmarkSubmissionId()
                    : null;
            return failureResponse("NOOP_TERMINAL", projectId, benchmarkSubmissionId, project, null);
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
            String status = recordReferenceTemplatePreparationFailure(
                    projectId,
                    project.getUserId(),
                    request,
                    failureCategory,
                    failureSummary,
                    occurredAt,
                    errorCode,
                    errorMessage
            );
            return failureResponse(status, projectId, null, project, null);
        }
        GenerationRequest requestedGenerationRequest = resolveRequestedGenerationFailureRequest(projectId, request, failureSource);
        UUID requestedBenchmarkSubmissionId = "benchmark".equalsIgnoreCase(failureSource)
                ? request.benchmarkSubmissionId()
                : null;
        BenchmarkSubmission preResolvedBenchmarkSubmission = "benchmark".equalsIgnoreCase(failureSource)
                ? resolveBenchmarkFailureSubmission(projectId, request)
                : null;
        if (preResolvedBenchmarkSubmission != null
                && (preResolvedBenchmarkSubmission.getStatus() == BenchmarkSubmissionStatus.COMPLETED
                || preResolvedBenchmarkSubmission.getStatus() == BenchmarkSubmissionStatus.FAILED)) {
            log.info("종료된 benchmark submission의 failure 콜백을 무시합니다: project_id={} benchmark_submission_id={} status={}",
                    projectId, preResolvedBenchmarkSubmission.getBenchmarkSubmissionId(), preResolvedBenchmarkSubmission.getStatus());
            return failureResponse(
                    "NOOP_TERMINAL",
                    projectId,
                    preResolvedBenchmarkSubmission.getBenchmarkSubmissionId(),
                    project,
                    preResolvedBenchmarkSubmission
            );
        }
        PlanningSession failurePlanningSession = null;
        PlanningView failurePlanningView = null;
        if ("planning".equalsIgnoreCase(failureSource)) {
            failurePlanningSession = resolvePlanningSession(
                    projectId,
                    request.planningSessionId(),
                    "revise",
                    request.attemptId()
            );
            failurePlanningView = planningViewRepository.findById(projectId).orElse(null);
            if (failurePlanningSession.getStatus() == PlanningStatus.READY_FOR_APPROVAL
                    || failurePlanningSession.getStatus() == PlanningStatus.APPROVED
                    || failurePlanningSession.getStatus() == PlanningStatus.CANCELLED
                    || failurePlanningSession.getStatus() == PlanningStatus.FAILED) {
                log.info("종료된 planning session의 failure 콜백을 무시합니다: project_id={} planning_session_id={} status={}",
                        projectId, failurePlanningSession.getPlanningSessionId(), failurePlanningSession.getStatus());
                return failureResponse("NOOP_TERMINAL", projectId, null, project, null);
            }
            if (isStalePlanningAttempt(projectId, failurePlanningSession, request.attemptId())) {
                log.info("stale planning failure callback ignored: project_id={} planning_session_id={} callback_attempt_id={} active_attempt_id={} failure_category={}",
                        projectId,
                        failurePlanningSession.getPlanningSessionId(),
                        request.attemptId(),
                        failurePlanningSession.getActiveAttemptId(),
                        failureCategory);
                return failureResponse("NOOP_STALE", projectId, null, project, null);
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
                return failureResponse("NOOP_DUPLICATE", projectId, null, project, null);
            }
            planAccessService.requireAdmitted(project.getUserId(), failurePlanningSession.getPlanningSessionId());
        }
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
                    preResolvedBenchmarkSubmission
            );
        }
        GenerationRequest failureGenerationRequest = null;
        GenerationView failureGenerationView = null;
        BenchmarkSubmission failureBenchmarkSubmission = preResolvedBenchmarkSubmission;
        ProjectView failureProjectView = null;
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
                return failureResponse("NOOP_MISSING_TARGET", projectId, null, project, null);
            }
            if (generationRequestId != null && isStaleGenerationFailure(project, failureGenerationView, generationRequestId)) {
                log.info("stale generation failure callback ignored: project_id={} generation_request_id={} failure_category={}",
                        projectId, generationRequestId, failureCategory);
                return failureResponse("NOOP_STALE", projectId, null, project, null);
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
                return failureResponse("NOOP_DUPLICATE", projectId, null, project, null);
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
                        failureBenchmarkSubmission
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
            planAccessService.fail(project.getUserId(), session.getPlanningSessionId());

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
                planAccessService.fail(project.getUserId(), generationRequestId);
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
            }
        }
        planAccessService.fail(project.getUserId(), projectId);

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
                failureBenchmarkSubmission
        );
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
            BenchmarkSubmission submission
    ) {
        return new ProjectFailureRecordResponse(
                status,
                projectId,
                benchmarkSubmissionId,
                project.getStatus().name(),
                submission != null ? submission.getStatus().name() : null
        );
    }

    private String recordReferenceTemplatePreparationFailure(
            UUID projectId,
            UUID userId,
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
            return "APPLIED_PREPARATION";
        }
        ReferenceTemplatePreparation preparation = referenceTemplatePreparationRepository
                .findByPreparationIdAndProjectId(preparationId, projectId)
                .orElse(null);
        if (preparation == null) {
            log.warn("reference template preparation failure callback ignored because preparation row is missing: project_id={} preparation_id={} failure_category={}",
                    projectId, preparationId, failureCategory);
            return "APPLIED_PREPARATION";
        }
        if (preparation.getStatus() == ReferenceTemplatePreparationStatus.COMPLETED) {
            log.info("완료된 reference template preparation의 failure 콜백을 무시합니다: project_id={} preparation_id={}",
                    projectId, preparationId);
            return "NOOP_TERMINAL";
        }
        if (preparation.getStatus() == ReferenceTemplatePreparationStatus.FAILED) {
            log.info("중복 reference template preparation failure record를 무시합니다: project_id={} preparation_id={} failure_category={}",
                    projectId, preparationId, failureCategory);
            return "NOOP_DUPLICATE";
        }

        preparation.markFailed(errorCode, errorMessage);
        referenceTemplatePreparationRepository.save(preparation);
        planAccessService.fail(userId, preparationId);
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
        return "APPLIED_PREPARATION";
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
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.PLAN_OPERATION_CONFLICT,
                        "승인된 planning session을 찾을 수 없습니다."
                ));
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
