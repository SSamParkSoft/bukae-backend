package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.request.SubmitReferenceSelectionRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.dto.response.ReferenceSelectionResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.ReferenceSelection;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.repository.ReferenceSelectionRepository;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitReferenceSelectionSignal;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectBenchmarkService {

    private static final Set<String> ALLOWED_BENCHMARK_FIXTURES = Set.of(
            "product-hook-proof-fastcut",
            "testimonial-demo-cta",
            "talking-head-problem-solution",
            "default",
            "product",
            "testimonial",
            "talking-head"
    );

    private static final Set<String> ALLOWED_REFERENCE_DIMENSIONS = Set.of(
            "structure",
            "edit_style",
            "subtitle_style",
            "tone",
            "hook_idea",
            "demo_style",
            "overall_feel"
    );

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final ReferenceSelectionRepository referenceSelectionRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;

    @Transactional
    public BenchmarkSubmissionResponse submitBenchmark(
            UUID projectId,
            UUID userId,
            SubmitBenchmarkRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        validateBenchmarkSubmissionAllowed(project);

        String normalizedSourceUrl = normalizeUrl(request.sourceUrl());
        BenchmarkPlatformType platformType = detectPlatformType(normalizedSourceUrl);

        if (platformType == BenchmarkPlatformType.OTHER) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "지원하지 않는 벤치마크 플랫폼입니다.");
        }

        BenchmarkSubmission submission = BenchmarkSubmission.create(
                projectId,
                request.sourceUrl().trim(),
                normalizedSourceUrl,
                platformType,
                normalizeStringList(request.requestedReferencePoints())
        );
        benchmarkSubmissionRepository.save(submission);

        project.cacheBenchmarkUrl(normalizedSourceUrl);
        project.updateStatus(ProjectStatus.BENCHMARK_ANALYZING, ProjectCurrentStep.BENCHMARK_ANALYSIS);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "벤치마크 분석을 준비 중입니다.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.BENCHMARK_SUBMITTED,
                "벤치마크 URL이 제출되었습니다.",
                Map.of(
                        "sourceUrl", request.sourceUrl().trim(),
                        "normalizedSourceUrl", normalizedSourceUrl,
                        "platformType", platformType.name(),
                        "requestedReferencePoints", submission.getRequestedReferencePoints() != null
                                ? submission.getRequestedReferencePoints()
                                : List.of()
                )
        ));

        temporalWorkflowGateway.submitBenchmark(new ProjectWorkflowSubmitBenchmarkSignal(
                projectId,
                submission.getBenchmarkSubmissionId(),
                request.sourceUrl().trim(),
                normalizedSourceUrl,
                platformType.name(),
                submission.getRequestedReferencePoints()
        ));

        log.info("벤치마크 제출 완료: project_id={}, benchmark_submission_id={}, platform={}",
                projectId, submission.getBenchmarkSubmissionId(), platformType);

        return BenchmarkSubmissionResponse.from(
                projectId,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                submission
        );
    }

    public BenchmarkAnalysisResponse getBenchmarkAnalysis(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);

        BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "아직 제출된 벤치마크가 없습니다."));

        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);

        if (analysis == null) {
            BenchmarkAnalysisResponse pendingResponse = BenchmarkAnalysisResponse.pending(
                    projectId,
                    submission,
                    project.getStatus().name(),
                    project.getCurrentStep().name()
            );
            log.info(
                    "벤치마크 분석 조회 완료: project_id={} benchmark_submission_id={} analysis_status={} ready_for_reference_selection={} pending=true",
                    projectId,
                    pendingResponse.benchmarkSubmissionId(),
                    pendingResponse.analysisStatus(),
                    pendingResponse.readyForReferenceSelection()
            );
            return pendingResponse;
        }

        BenchmarkAnalysisResponse response = BenchmarkAnalysisResponse.from(
                projectId,
                submission,
                analysis,
                project.getStatus().name(),
                project.getCurrentStep().name()
        );
        Map<String, Object> analysisRawPayload = copyMap(response.analysisRawPayload());
        Map<String, Object> normalizedTabs = nestedMap(analysisRawPayload.get("normalized_analysis_tabs"));
        Map<String, Object> benchmarkBreakdown = nestedMap(analysisRawPayload.get("benchmark_breakdown"));
        Map<String, Object> frameBankSummary = nestedMap(analysisRawPayload.get("frame_bank_summary"));
        Map<String, Object> deepDiveAnalysis = nestedMap(analysisRawPayload.get("deep_dive_analysis"));
        Map<String, Object> evidenceSummary = nestedMap(analysisRawPayload.get("analysis_evidence_summary"));
        log.info(
                "벤치마크 분석 조회 완료: project_id={} benchmark_submission_id={} benchmark_analysis_id={} analysis_status={} analysis_version={} raw_keys={} normalized_tabs={} scene_count={} frame_bank_frames={} deep_dive_present={} deep_dive_sections={} evidence_keys={}",
                projectId,
                response.benchmarkSubmissionId(),
                response.benchmarkAnalysisId(),
                response.analysisStatus(),
                response.analysisVersion(),
                analysisRawPayload.keySet(),
                normalizedTabs.keySet(),
                collectionSize(benchmarkBreakdown.get("scenes")),
                intValue(frameBankSummary.get("frame_count")),
                !deepDiveAnalysis.isEmpty(),
                deepDiveAnalysis.keySet(),
                evidenceSummary.keySet()
        );
        return response;
    }

    @Transactional
    public ReferenceSelectionResponse submitReferenceSelection(
            UUID projectId,
            UUID userId,
            SubmitReferenceSelectionRequest request
    ) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findTopByProjectIdAndStatusOrderByCompletedAtDesc(
                        projectId,
                        BenchmarkAnalysisStatus.COMPLETED
                )
                .orElseThrow(() -> new BusinessException(
                        ErrorCode.INVALID_INPUT_VALUE,
                        "분석이 완료된 뒤에만 참고 요소를 선택할 수 있습니다."
                ));

        List<String> normalizedDimensions = normalizeReferenceDimensions(request.selectedDimensions());

        ReferenceSelection selection = ReferenceSelection.create(
                projectId,
                analysis.getBenchmarkAnalysisId(),
                normalizedDimensions,
                trimToNull(request.selectionNotes())
        );
        referenceSelectionRepository.save(selection);

        project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.CATEGORY_SELECTION);
        projectRepository.save(project);

        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));
        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "참고 요소 선택이 완료되었습니다. 카테고리를 선택해 주세요.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.REFERENCE_SELECTION_SUBMITTED,
                "참고 요소 선택이 저장되었습니다.",
                Map.of(
                        "benchmarkAnalysisId", analysis.getBenchmarkAnalysisId().toString(),
                        "selectedDimensions", normalizedDimensions,
                        "selectionNotes", selection.getSelectionNotes() != null ? selection.getSelectionNotes() : ""
                )
        ));

        temporalWorkflowGateway.submitReferenceSelection(new ProjectWorkflowSubmitReferenceSelectionSignal(
                projectId,
                selection.getReferenceSelectionId(),
                analysis.getBenchmarkAnalysisId(),
                normalizedDimensions,
                selection.getSelectionNotes()
        ));

        log.info("참고 요소 선택 저장 완료: project_id={}, reference_selection_id={}",
                projectId, selection.getReferenceSelectionId());

        return ReferenceSelectionResponse.from(
                projectId,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                selection
        );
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

    private void validateBenchmarkSubmissionAllowed(Project project) {
        if (project.getStatus() == ProjectStatus.BENCHMARK_ANALYZING
                || project.getStatus() == ProjectStatus.BENCHMARK_SUBMITTED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 벤치마크 분석이 진행 중입니다.");
        }

        if (project.getStatus() == ProjectStatus.INTAKE_READY
                || project.getStatus() == ProjectStatus.PLANNING_READY
                || project.getStatus() == ProjectStatus.PLANNING_IN_PROGRESS
                || project.getStatus() == ProjectStatus.BRIEF_REVIEW_READY
                || project.getStatus() == ProjectStatus.BRIEF_APPROVED
                || project.getStatus() == ProjectStatus.GENERATION_IN_PROGRESS
                || project.getStatus() == ProjectStatus.COMPLETED
                || project.getStatus() == ProjectStatus.CANCELLED) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    "현재 단계에서는 벤치마크를 다시 제출할 수 없습니다."
            );
        }
    }

    private String normalizeUrl(String rawUrl) {
        String trimmed = rawUrl == null ? "" : rawUrl.trim();
        try {
            URI uri = new URI(trimmed);
            String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
            if (scheme == null) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "URL 형식이 올바르지 않습니다.");
            }
            if (scheme.equals("fixture")) {
                String fixtureId = normalizeFixtureId(uri);
                validateFixtureId(fixtureId);
                return "fixture://" + fixtureId;
            }
            if (uri.getHost() == null) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "URL 형식이 올바르지 않습니다.");
            }
            if (!scheme.equals("http") && !scheme.equals("https")) {
                throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "http/https URL만 허용됩니다.");
            }
            String host = uri.getHost().toLowerCase(Locale.ROOT);
            String path = uri.getRawPath() == null || uri.getRawPath().isBlank() ? "/" : uri.getRawPath();
            String query = uri.getRawQuery();
            return scheme + "://" + host + path + (query != null && !query.isBlank() ? "?" + query : "");
        } catch (URISyntaxException ex) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "URL 형식이 올바르지 않습니다.");
        }
    }

    private BenchmarkPlatformType detectPlatformType(String normalizedUrl) {
        URI uri = URI.create(normalizedUrl);
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase(Locale.ROOT) : "";
        if ("fixture".equals(scheme)) {
            return BenchmarkPlatformType.FIXTURE;
        }
        String host = uri.getHost().toLowerCase(Locale.ROOT);

        if (host.contains("youtube.com") || host.contains("youtu.be")) {
            return BenchmarkPlatformType.YOUTUBE;
        }
        if (host.contains("instagram.com")) {
            return BenchmarkPlatformType.INSTAGRAM;
        }
        if (host.contains("tiktok.com")) {
            return BenchmarkPlatformType.TIKTOK;
        }
        return BenchmarkPlatformType.OTHER;
    }

    private String normalizeFixtureId(URI uri) {
        String candidate = uri.getHost();
        if (candidate == null || candidate.isBlank()) {
            candidate = uri.getPath();
        }
        if (candidate == null) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "fixture URL 형식이 올바르지 않습니다.");
        }
        String normalized = candidate.replaceFirst("^/+", "").trim().toLowerCase(Locale.ROOT);
        if (normalized.isBlank()) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "fixture id는 필수입니다.");
        }
        return normalized;
    }

    private void validateFixtureId(String fixtureId) {
        if (!ALLOWED_BENCHMARK_FIXTURES.contains(fixtureId)) {
            throw new BusinessException(
                    ErrorCode.INVALID_INPUT_VALUE,
                    "알 수 없는 benchmark fixture입니다. 허용값: " + String.join(", ", ALLOWED_BENCHMARK_FIXTURES)
            );
        }
    }

    private List<String> normalizeStringList(List<String> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .filter(value -> value != null && !value.isBlank())
                .map(String::trim)
                .distinct()
                .toList();
    }

    private List<String> normalizeReferenceDimensions(List<String> values) {
        List<String> normalized = normalizeStringList(values).stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .toList();

        boolean hasInvalid = normalized.stream().anyMatch(value -> !ALLOWED_REFERENCE_DIMENSIONS.contains(value));
        if (hasInvalid) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "허용되지 않은 참고 요소가 포함되어 있습니다.");
        }

        return normalized;
    }

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private Map<String, Object> copyMap(Map<String, Object> source) {
        return source != null ? new LinkedHashMap<>(source) : Map.of();
    }

    private Map<String, Object> nestedMap(Object raw) {
        if (raw instanceof Map<?, ?> mapValue) {
            Map<String, Object> normalized = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : mapValue.entrySet()) {
                if (entry.getKey() != null) {
                    normalized.put(entry.getKey().toString(), entry.getValue());
                }
            }
            return normalized;
        }
        return Map.of();
    }

    private int collectionSize(Object raw) {
        if (raw instanceof java.util.Collection<?> collection) {
            return collection.size();
        }
        return 0;
    }

    private int intValue(Object raw) {
        if (raw instanceof Number number) {
            return number.intValue();
        }
        if (raw != null) {
            try {
                return Integer.parseInt(raw.toString());
            } catch (NumberFormatException ignored) {
                return 0;
            }
        }
        return 0;
    }
}
