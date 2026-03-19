package com.java.bukae.project.runtime;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.internal.request.BenchmarkAnalysisCompleteRequest;
import com.java.bukae.project.dto.internal.request.GenerationCompleteRequest;
import com.java.bukae.project.dto.internal.request.PlanningResultUpsertRequest;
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
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "reference selection을 찾을 수 없습니다."));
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
                .map(message -> Map.<String, Object>of(
                        "role", message.getRole(),
                        "message_type", message.getMessageType(),
                        "content", message.getContent() != null ? message.getContent() : ""
                ))
                .toList();

        Map<String, Object> intakeContext = new LinkedHashMap<>();
        intakeContext.put("category", intakeSubmission.getCategory().name());
        intakeContext.put("intake_version_no", intakeSubmission.getVersionNo());
        intakeContext.put("required_fields_completed", true);
        intakeContext.put("missing_fields", List.of());
        intakeContext.put("raw_input_summary", stringValue(
                intakeSubmission.getNormalizedFormPayload() != null
                        ? intakeSubmission.getNormalizedFormPayload().get("raw_input_summary")
                        : null,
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

        return new PlanningExecutionContextResponse(
                projectId,
                project.getCategory() != null ? project.getCategory().name() : intakeSubmission.getCategory().name(),
                planningSession != null ? planningSession.getPlanningSessionId() : null,
                planningSession != null && hasText(planningSession.getPlanningMode()) ? planningSession.getPlanningMode() : "initial",
                project.getStatus().name(),
                project.getCurrentStep().name(),
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getRiskReport() != null ? benchmarkAnalysis.getRiskReport() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                referenceSelection.getSelectedDimensions() != null ? referenceSelection.getSelectedDimensions() : List.of(),
                referenceSelection.getSelectionNotes(),
                intakeContext,
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of(),
                messages,
                latestBriefPayload
        );
    }

    @Transactional
    public void upsertPlanningResult(UUID projectId, PlanningResultUpsertRequest request) {
        Project project = findProject(projectId);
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
                safeListOfMaps(request.clarifyingQuestions())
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
                benchmarkAnalysis.getBenchmarkProfile() != null ? benchmarkAnalysis.getBenchmarkProfile() : Map.of(),
                benchmarkAnalysis.getBenchmarkDna() != null ? benchmarkAnalysis.getBenchmarkDna() : Map.of(),
                benchmarkAnalysis.getAnalysisRawPayload() != null ? benchmarkAnalysis.getAnalysisRawPayload() : Map.of(),
                factSheet.getFactSheetPayload() != null ? factSheet.getFactSheetPayload() : Map.of()
        );
    }

    @Transactional
    public void completeGeneration(UUID projectId, UUID generationRequestId, GenerationCompleteRequest request) {
        Project project = findProject(projectId);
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
        projectView.updateSummaries(null, GenerationStatus.COMPLETED, "guide.json과 script.md 생성이 완료되었습니다.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.GENERATION_COMPLETED,
                "생성이 완료되었습니다.",
                Map.of("generationRequestId", generationRequestId.toString())
        ));
    }

    private Project findProject(UUID projectId) {
        return projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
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
            return ContentCategory.valueOf(rawCategory.trim().toUpperCase());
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
                .map(artifact -> Map.<String, Object>of(
                        "artifact_type", artifact.artifactType(),
                        "public_url", artifact.publicUrl() != null ? artifact.publicUrl() : "",
                        "storage_key", artifact.storageKey()
                ))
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
