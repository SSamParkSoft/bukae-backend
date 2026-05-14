package com.java.bukae.project.runtime;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
import com.java.bukae.project.dto.internal.request.ProjectFailureRecordRequest;
import com.java.bukae.project.dto.internal.response.BenchmarkExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.GenerationExecutionContextResponse;
import com.java.bukae.project.dto.internal.response.PlanningExecutionContextResponse;
import com.java.bukae.project.entity.BenchmarkAnalysisView;
import com.java.bukae.project.dto.response.GeneratedArtifactResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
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
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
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
import com.java.bukae.project.repository.ProjectViewRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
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
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectRuntimeInternalService {

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;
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
    private final BenchmarkExecutionContextAssembler benchmarkExecutionContextAssembler;
    private final PlanningExecutionContextAssembler planningExecutionContextAssembler;
    private final GenerationExecutionContextAssembler generationExecutionContextAssembler;

    public BenchmarkExecutionContextResponse getBenchmarkExecutionContext(UUID projectId) {
        Project project = findProject(projectId);
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));
        return benchmarkExecutionContextAssembler.assemble(project, submission);
    }

    @Transactional
    public void completeBenchmarkAnalysis(UUID projectId, BenchmarkAnalysisCompleteRequest request) {
        Project project = findProject(projectId);
        if (isCancelled(project)) {
            log.info("취소된 프로젝트의 benchmark analysis 완료를 무시합니다: project_id={}", projectId);
            return;
        }
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findById(request.benchmarkSubmissionId())
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));

        BenchmarkAnalysis analysis = BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .analysisVersion(hasText(request.analysisVersion()) ? request.analysisVersion().trim() : "temporal.benchmark.v1")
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
                .analysisRawPayload(copyMap(request.analysisRawPayload()))
                .completedAt(LocalDateTime.now())
                .build();
        benchmarkAnalysisRepository.save(analysis);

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
    }

    public PlanningExecutionContextResponse getPlanningExecutionContext(UUID projectId) {
        Project project = findProject(projectId);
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
        return planningExecutionContextAssembler.assemble(
                project,
                benchmarkAnalysis,
                intakeSubmission,
                factSheet,
                planningView,
                planningSession,
                latestBrief
        );
    }

    @Transactional
    public void upsertPlanningResult(UUID projectId, PlanningResultUpsertRequest request) {
        Project project = findProject(projectId);
        if (isCancelled(project)) {
            log.info("취소된 프로젝트의 planning result upsert를 무시합니다: project_id={}", projectId);
            return;
        }
        PlanningSession session = resolvePlanningSession(projectId, request.planningSessionId(), request.planningMode());
        PlanningStatus planningStatus = parsePlanningStatus(request.planningStatus());
        Map<String, Object> planningArtifacts = copyMap(request.planningArtifacts());
        Map<String, Object> planningSurface = objectMap(planningArtifacts.get("planning_surface"));
        Map<String, Object> detailGapState = resolveDetailGapState(planningArtifacts, planningSurface);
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

        PlanningView planningView = planningViewRepository.findById(projectId)
                .orElseGet(() -> PlanningView.create(projectId, session.getPlanningSessionId()));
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
        }
        log.info("planning result 저장 완료: project_id={} planning_session_id={} planning_status={} brief_version_id={} brief_status={} project_status={} current_step={}",
                projectId,
                session.getPlanningSessionId(),
                planningStatus,
                briefVersion.getBriefVersionId(),
                briefVersion.getStatus(),
                project.getStatus(),
                project.getCurrentStep());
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

    public GenerationExecutionContextResponse getGenerationExecutionContext(UUID projectId, UUID generationRequestId) {
        GenerationRequest generationRequest = generationRequestRepository.findByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));
        BriefVersion briefVersion = briefVersionRepository.findByBriefVersionIdAndProjectId(
                        generationRequest.getBriefVersionId(),
                        projectId
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "brief version을 찾을 수 없습니다."));
        BenchmarkAnalysis benchmarkAnalysis = benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                        projectId,
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark analysis를 찾을 수 없습니다."));
        ProductFactSheet factSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "product fact sheet를 찾을 수 없습니다."));
        PlanningView planningView = planningViewRepository.findById(projectId).orElse(null);
        return generationExecutionContextAssembler.assemble(
                projectId,
                generationRequestId,
                generationRequest,
                briefVersion,
                benchmarkAnalysis,
                factSheet,
                planningView
        );
    }

    @Transactional
    public void completeGeneration(UUID projectId, UUID generationRequestId, GenerationCompleteRequest request) {
        Project project = findProject(projectId);
        if (isCancelled(project)) {
            log.info("취소된 프로젝트의 generation 완료를 무시합니다: project_id={}, generation_request_id={}",
                    projectId, generationRequestId);
            return;
        }
        GenerationRequest generationRequest = generationRequestRepository.findByGenerationRequestIdAndProjectId(generationRequestId, projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "generation request를 찾을 수 없습니다."));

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

        generationRequest.updateStatus(GenerationStatus.COMPLETED);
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
    }

    @Transactional
    public void updateBenchmarkProgress(UUID projectId, UUID benchmarkSubmissionId, Map<String, Object> progressDetail) {
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findByBenchmarkSubmissionIdAndProjectId(
                        benchmarkSubmissionId,
                        projectId
                )
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));
        Map<String, Object> progress = new LinkedHashMap<>(progressDetail == null ? Map.of() : progressDetail);
        progress.putIfAbsent("stageTotal", BenchmarkSubmission.BENCHMARK_PROGRESS_STAGE_TOTAL);
        progress.put("updatedAt", LocalDateTime.now().toString());
        submission.updateProgress(progress);
        benchmarkSubmissionRepository.save(submission);
    }

    @Transactional
    public void recordProjectFailure(UUID projectId, ProjectFailureRecordRequest request) {
        Project project = findProject(projectId);
        LocalDateTime occurredAt = parseOccurredAt(request.occurredAt());
        String failureSummary = defaultIfBlank(request.failureSummary(), "프로젝트 처리 중 오류가 발생했습니다.");
        String failureCategory = defaultIfBlank(request.failureCategory(), "unknown");
        String failureSource = defaultIfBlank(request.source(), "project");
        String suggestedAction = defaultIfBlank(request.suggestedAction(), "설정과 입력값을 확인한 뒤 다시 시도해 주세요.");
        String errorCode = defaultIfBlank(request.errorCode(), failureCategory);
        String errorMessage = defaultIfBlank(request.errorMessage(), failureSummary);

        project.markFailed(errorCode, errorMessage);
        projectRepository.save(project);

        if ("planning".equalsIgnoreCase(failureSource)) {
            PlanningSession session = resolvePlanningSession(projectId, request.planningSessionId(), "revise");
            session.updateStatus(PlanningStatus.FAILED);
            session.updateSummary(failureSummary);
            planningSessionRepository.save(session);

            PlanningView planningView = planningViewRepository.findById(projectId)
                    .orElseGet(() -> PlanningView.create(projectId, session.getPlanningSessionId()));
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
            planningViewRepository.save(planningView);
        }

        if ("generation".equalsIgnoreCase(failureSource)) {
            GenerationRequest generationRequest = request.generationRequestId() != null
                    ? generationRequestRepository.findByGenerationRequestIdAndProjectId(request.generationRequestId(), projectId).orElse(null)
                    : generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId).orElse(null);
            UUID generationRequestId = generationRequest != null ? generationRequest.getGenerationRequestId() : request.generationRequestId();
            if (generationRequest != null) {
                generationRequest.markFailed(errorCode, errorMessage);
                generationRequestRepository.save(generationRequest);
            }

            GenerationView generationView = generationViewRepository.findById(projectId)
                    .orElseGet(() -> GenerationView.create(projectId));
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
            BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                    .orElse(null);
            if (submission != null) {
                submission.markFailed(
                        failureCategory,
                        failureSummary,
                        benchmarkFailureProgress(request, failureCategory, failureSummary, occurredAt)
                );
                benchmarkSubmissionRepository.save(submission);
            }
        }

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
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
                        "signalName", defaultIfBlank(request.signalName(), ""),
                        "operationName", defaultIfBlank(request.operationName(), ""),
                        "failureStage", defaultIfBlank(request.failureStage(), ""),
                        "failureCategory", failureCategory,
                        "retryable", request.retryable(),
                        "suggestedAction", suggestedAction,
                        "source", failureSource
                )
        ));
    }

    private Map<String, Object> benchmarkFailureProgress(
            ProjectFailureRecordRequest request,
            String failureCategory,
            String failureSummary,
            LocalDateTime occurredAt
    ) {
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("stage", defaultIfBlank(request.failureStage(), "benchmark_analysis"));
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

    private boolean isCancelled(Project project) {
        return project.getStatus() == ProjectStatus.CANCELLED;
    }

    private PlanningSession resolvePlanningSession(UUID projectId, UUID requestedSessionId, String planningMode) {
        if (requestedSessionId != null) {
            return planningSessionRepository.findById(requestedSessionId)
                    .orElseGet(() -> planningSessionRepository.save(PlanningSession.create(projectId, defaultIfBlank(planningMode, "initial"))));
        }
        return planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseGet(() -> planningSessionRepository.save(PlanningSession.create(projectId, defaultIfBlank(planningMode, "initial"))));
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

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private String defaultIfBlank(String value, String fallback) {
        return hasText(value) ? value.trim() : fallback;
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
