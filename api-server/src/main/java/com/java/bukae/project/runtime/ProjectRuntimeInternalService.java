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
import com.java.bukae.project.entity.ReferenceSelection;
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
import com.java.bukae.project.repository.ReferenceSelectionRepository;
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
    private final ReferenceSelectionRepository referenceSelectionRepository;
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

    public BenchmarkExecutionContextResponse getBenchmarkExecutionContext(UUID projectId) {
        BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "benchmark submission을 찾을 수 없습니다."));

        return new BenchmarkExecutionContextResponse(
                projectId,
                submission.getBenchmarkSubmissionId(),
                submission.getSourceUrl(),
                submission.getNormalizedSourceUrl(),
                submission.getPlatformType() != null ? submission.getPlatformType().name() : "OTHER",
                submission.getRequestedReferencePoints() != null ? submission.getRequestedReferencePoints() : List.of()
        );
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

        project.updateStatus(ProjectStatus.REFERENCE_SELECTION_READY, ProjectCurrentStep.REFERENCE_SELECTION);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "분석이 완료되었습니다. 참고 요소를 선택해 주세요.");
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
        ReferenceSelection referenceSelection = referenceSelectionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        IntakeSubmission intakeSubmission = intakeSubmissionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "intake submission을 찾을 수 없습니다."));
        ProductFactSheet factSheet = productFactSheetRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "product fact sheet를 찾을 수 없습니다."));
        PlanningSession planningSession = planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        BriefVersion latestBrief = briefVersionRepository.findTopByProjectIdOrderByVersionNoDesc(projectId)
                .orElse(null);

        List<Map<String, Object>> messages = planningSession == null
                ? List.of()
                : planningMessageRepository.findByPlanningSessionIdOrderByCreatedAtAsc(planningSession.getPlanningSessionId())
                .stream()
                .map(message -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("role", message.getRole());
                    item.put("message_type", message.getMessageType());
                    item.put("content", message.getContent() != null ? message.getContent() : "");
                    if (message.getPayload() != null && !message.getPayload().isEmpty()) {
                        item.put("payload", message.getPayload());
                    }
                    return item;
                })
                .toList();

        Map<String, Object> intakeContext = new LinkedHashMap<>();
        Map<String, Object> normalizedFormPayload = intakeSubmission.getNormalizedFormPayload() != null
                ? intakeSubmission.getNormalizedFormPayload()
                : Map.of();
        intakeContext.put("category", intakeSubmission.getCategory().canonicalName());
        intakeContext.put("intake_version_no", intakeSubmission.getVersionNo());
        intakeContext.put("required_fields_completed", normalizedFormPayload.getOrDefault("required_fields_completed", true));
        intakeContext.put("missing_fields", normalizedFormPayload.getOrDefault("missing_fields", List.of()));
        intakeContext.put("input_quality", normalizedFormPayload.getOrDefault("input_quality", Map.of()));
        intakeContext.put("raw_input_summary", stringValue(
                normalizedFormPayload.get("raw_input_summary"),
                ""
        ));

        Map<String, Object> latestBriefPayload = new LinkedHashMap<>();
        if (latestBrief != null) {
            latestBriefPayload.put("brief_version_id", latestBrief.getBriefVersionId());
            latestBriefPayload.put("status", latestBrief.getStatus().name());
            latestBriefPayload.put("title", latestBrief.getTitle());
            latestBriefPayload.put("project_brief", latestBrief.getProjectBrief() != null ? latestBrief.getProjectBrief() : Map.of());
            latestBriefPayload.put("adaptation_rules", latestBrief.getAdaptationRules() != null ? latestBrief.getAdaptationRules() : Map.of());
            latestBriefPayload.put("risk_report", latestBrief.getRiskReport() != null ? latestBrief.getRiskReport() : Map.of());
            latestBriefPayload.put("planning_summary", latestBrief.getPlanningSummary() != null ? latestBrief.getPlanningSummary() : "");
        }
        Map<String, Object> latestGenerationFeedback = buildLatestGenerationFeedback(projectId);

        return new PlanningExecutionContextResponse(
                projectId,
                project.getCategory() != null ? project.getCategory().canonicalName() : intakeSubmission.getCategory().canonicalName(),
                planningSession != null ? planningSession.getPlanningSessionId() : null,
                planningSession != null && hasText(planningSession.getPlanningMode()) ? planningSession.getPlanningMode() : "initial",
                project.getStatus().name(),
                project.getCurrentStep().name(),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getRiskReport() != null ? benchmarkAnalysis.getRiskReport() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                referenceSelection != null && referenceSelection.getSelectedDimensions() != null
                        ? referenceSelection.getSelectedDimensions()
                        : List.of(),
                referenceSelection != null ? referenceSelection.getSelectionNotes() : null,
                intakeContext,
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of(),
                messages,
                latestBriefPayload,
                latestGenerationFeedback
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
        session.updatePlanningMode(hasText(request.planningMode()) ? request.planningMode().trim() : "initial");
        session.updateStatus(planningStatus);
        session.updateSummary(trimToNull(request.latestSummary()));
        planningSessionRepository.save(session);

        if (hasText(request.assistantMessage())) {
            planningMessageRepository.save(PlanningMessage.create(
                    session.getPlanningSessionId(),
                    projectId,
                    "assistant",
                    "system_summary",
                    request.assistantMessage().trim(),
                    null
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
                copyMap(request.planningArtifacts())
        );
        planningViewRepository.save(planningView);

        BriefVersion briefVersion = upsertBriefVersion(projectId, session, request, planningStatus);
        BriefView briefView = briefViewRepository.findById(projectId)
                .orElseGet(() -> BriefView.create(projectId));
        briefView.update(briefVersion);
        briefViewRepository.save(briefView);

        if (request.readyForApproval() || planningStatus == PlanningStatus.READY_FOR_APPROVAL) {
            project.updateStatus(ProjectStatus.BRIEF_REVIEW_READY, ProjectCurrentStep.BRIEF_REVIEW);
        } else {
            project.updateStatus(ProjectStatus.PLANNING_IN_PROGRESS, ProjectCurrentStep.PLANNING);
        }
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

        return new GenerationExecutionContextResponse(
                projectId,
                generationRequestId,
                briefVersion.getBriefVersionId(),
                generationRequest.getGenerationMode(),
                generationRequest.getVariantCount(),
                generationRequest.getPromptBundleVersion(),
                generationRequest.getModelRouteVersion(),
                briefVersion.getProjectBrief() != null ? briefVersion.getProjectBrief() : Map.of(),
                briefVersion.getAdaptationRules() != null ? briefVersion.getAdaptationRules() : Map.of(),
                briefVersion.getRiskReport() != null ? briefVersion.getRiskReport() : Map.of(),
                planningView != null && planningView.getCanonicalSlotState() != null ? planningView.getCanonicalSlotState() : Map.of(),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of()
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
        String scriptContent = request.scriptContent() != null ? request.scriptContent() : "";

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

    private Map<String, Object> buildLatestGenerationFeedback(UUID projectId) {
        GenerationRequest latestGenerationRequest = generationRequestRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);
        if (latestGenerationRequest == null) {
            return Map.of();
        }

        Map<String, Object> feedback = new LinkedHashMap<>();
        feedback.put("generation_request_id", latestGenerationRequest.getGenerationRequestId());
        feedback.put("brief_version_id", latestGenerationRequest.getBriefVersionId());
        feedback.put("generation_status", latestGenerationRequest.getStatus().name());
        feedback.put("generation_mode", latestGenerationRequest.getGenerationMode());
        feedback.put("variant_count", latestGenerationRequest.getVariantCount());
        feedback.put("last_error_code", trimToNull(latestGenerationRequest.getLastErrorCode()));
        feedback.put("last_error_message", trimToNull(latestGenerationRequest.getLastErrorMessage()));

        List<GeneratedArtifact> artifacts = generatedArtifactRepository.findByGenerationRequestIdOrderByCreatedAtAsc(
                latestGenerationRequest.getGenerationRequestId()
        );
        Map<String, Object> guideContent = extractArtifactContentMap(artifacts, GeneratedArtifactType.GUIDE_JSON);
        if (!guideContent.isEmpty()) {
            Map<String, Object> generationQualityReview = toObjectMap(guideContent.get("generation_quality_review"));
            Map<String, Object> generationScorecard = toObjectMap(guideContent.get("generation_scorecard"));
            Map<String, Object> scriptPayload = toObjectMap(guideContent.get("script_payload"));
            Map<String, Object> variantBundle = toObjectMap(guideContent.get("variant_bundle"));
            feedback.put("generation_quality_review", generationQualityReview);
            feedback.put("generation_scorecard", generationScorecard);
            feedback.put("script_payload", scriptPayload);
            feedback.put("variant_bundle", variantBundle);
            feedback.put("comparison_summary", stringValue(variantBundle.get("comparison_summary"), ""));
            feedback.put("selected_variant_scorecard", toObjectMap(variantBundle.get("selected_variant_scorecard")));
            feedback.put("selected_variant_id", stringValue(variantBundle.get("selected_variant_id"), ""));
            feedback.put("selected_variant_summary", buildSelectedVariantSummary(variantBundle));
            feedback.put("variant_scorecard", buildVariantScorecard(variantBundle));
        }

        String scriptPreview = extractArtifactContentText(artifacts, GeneratedArtifactType.SCRIPT_MD);
        if (hasText(scriptPreview)) {
            feedback.put("script_preview", scriptPreview.substring(0, Math.min(scriptPreview.length(), 500)));
        }
        return feedback;
    }

    private Map<String, Object> buildSelectedVariantSummary(Map<String, Object> variantBundle) {
        String selectedVariantId = stringValue(variantBundle.get("selected_variant_id"), "");
        if (!hasText(selectedVariantId)) {
            return Map.of();
        }
        List<Map<String, Object>> variants = variantBundle.get("variants") instanceof List<?> list
                ? castListOfMaps(list)
                : List.of();
        for (Map<String, Object> variant : variants) {
            if (selectedVariantId.equals(stringValue(variant.get("variant_id"), ""))) {
                Map<String, Object> qualityReview = toObjectMap(variant.get("quality_review"));
                Map<String, Object> scorecard = toObjectMap(variant.get("scorecard"));
                Map<String, Object> summary = new LinkedHashMap<>();
                summary.put("variant_id", selectedVariantId);
                summary.put("title", stringValue(variant.get("title"), ""));
                summary.put("focus", stringValue(variant.get("focus"), ""));
                summary.put("overall_score", variant.get("overall_score"));
                summary.put("approved", booleanValue(qualityReview.get("approved")));
                summary.put("verdict", stringValue(qualityReview.get("verdict"), ""));
                summary.put("corrective_actions", stringListFromObject(qualityReview.get("corrective_actions")));
                summary.put("risk_flags", stringListFromObject(qualityReview.get("risk_flags")));
                if (!scorecard.isEmpty()) {
                    summary.put("strengths", scorecard.getOrDefault("strengths", List.of()));
                    summary.put("weaknesses", scorecard.getOrDefault("weaknesses", List.of()));
                    summary.put("traceability", toObjectMap(scorecard.get("traceability")));
                }
                return summary;
            }
        }
        return Map.of();
    }

    private List<Map<String, Object>> buildVariantScorecard(Map<String, Object> variantBundle) {
        Object rawVariants = variantBundle.get("variants");
        if (!(rawVariants instanceof List<?> rawList)) {
            return List.of();
        }
        return castListOfMaps(rawList).stream()
                .map(variant -> {
                    Map<String, Object> scorecard = toObjectMap(variant.get("scorecard"));
                    if (!scorecard.isEmpty()) {
                        return scorecard;
                    }
                    Map<String, Object> qualityReview = toObjectMap(variant.get("quality_review"));
                    Map<String, Object> fallbackScorecard = new LinkedHashMap<>();
                    fallbackScorecard.put("variant_id", stringValue(variant.get("variant_id"), ""));
                    fallbackScorecard.put("title", stringValue(variant.get("title"), ""));
                    fallbackScorecard.put("focus", stringValue(variant.get("focus"), ""));
                    fallbackScorecard.put("overall_score", variant.get("overall_score"));
                    fallbackScorecard.put("approved", booleanValue(qualityReview.get("approved")));
                    fallbackScorecard.put("verdict", stringValue(qualityReview.get("verdict"), ""));
                    fallbackScorecard.put("corrective_actions", stringListFromObject(qualityReview.get("corrective_actions")));
                    fallbackScorecard.put("risk_flags", stringListFromObject(qualityReview.get("risk_flags")));
                    return fallbackScorecard;
                })
                .toList();
    }

    private Map<String, Object> extractArtifactContentMap(List<GeneratedArtifact> artifacts, GeneratedArtifactType artifactType) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == artifactType && artifact.getMetadata() != null) {
                return toObjectMap(artifact.getMetadata().get("content"));
            }
        }
        return Map.of();
    }

    private String extractArtifactContentText(List<GeneratedArtifact> artifacts, GeneratedArtifactType artifactType) {
        for (GeneratedArtifact artifact : artifacts) {
            if (artifact.getArtifactType() == artifactType && artifact.getMetadata() != null) {
                Object content = artifact.getMetadata().get("content");
                if (content != null) {
                    return content.toString();
                }
            }
        }
        return "";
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

    private List<Map<String, Object>> castListOfMaps(List<?> source) {
        return source.stream()
                .filter(Map.class::isInstance)
                .map(item -> toObjectMap(item))
                .toList();
    }

    private List<String> stringListFromObject(Object payload) {
        if (!(payload instanceof List<?> source)) {
            return List.of();
        }
        return source.stream()
                .filter(item -> item != null && !item.toString().isBlank())
                .map(item -> item.toString().trim())
                .distinct()
                .toList();
    }

    private Map<String, Object> toObjectMap(Object payload) {
        if (!(payload instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }

    private boolean booleanValue(Object value) {
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        return value != null && Boolean.parseBoolean(value.toString());
    }
}
