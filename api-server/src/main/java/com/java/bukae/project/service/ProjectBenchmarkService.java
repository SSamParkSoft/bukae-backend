package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.SubmitBenchmarkRequest;
import com.java.bukae.project.dto.response.BenchmarkAnalysisResponse;
import com.java.bukae.project.dto.response.BenchmarkFixedOverlayResponse;
import com.java.bukae.project.dto.response.BenchmarkSceneTranscriptItemResponse;
import com.java.bukae.project.dto.response.BenchmarkSceneTranscriptsResponse;
import com.java.bukae.project.dto.response.BenchmarkScriptTrackSegmentResponse;
import com.java.bukae.project.dto.response.BenchmarkSubmissionResponse;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkAnalysisStatus;
import com.java.bukae.project.entity.BenchmarkAnalysisView;
import com.java.bukae.project.entity.BenchmarkPlatformType;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.BenchmarkSubmissionStatus;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectCurrentStep;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectStatus;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.BenchmarkAnalysisRepository;
import com.java.bukae.project.repository.BenchmarkAnalysisViewRepository;
import com.java.bukae.project.repository.BenchmarkSubmissionRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.user.service.credit.CreditCostPolicy;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditTier;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectBenchmarkService {

    private static final String CURRENT_BENCHMARK_ANALYSIS_VERSION = "temporal.benchmark.v3";
    private static final Duration BENCHMARK_CACHE_TTL = Duration.ofDays(7);
    private static final String SCENE_TRANSCRIPTS_PENDING = "BENCHMARK_ANALYSIS_NOT_COMPLETED";
    private static final String SCENE_TRANSCRIPTS_MISSING = "SCENE_TRANSCRIPTS_NOT_COLLECTED_FOR_ANALYSIS_VERSION";
    private static final String SCRIPT_TRACKS_V1 = "benchmark_script_tracks.v1";

    private static final Set<String> ALLOWED_BENCHMARK_FIXTURES = Set.of(
            "product-hook-proof-fastcut",
            "testimonial-demo-cta",
            "talking-head-problem-solution",
            "default",
            "product",
            "testimonial",
            "talking-head"
    );

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final BenchmarkSubmissionRepository benchmarkSubmissionRepository;
    private final BenchmarkAnalysisRepository benchmarkAnalysisRepository;
    private final BenchmarkAnalysisViewRepository benchmarkAnalysisViewRepository;
    private final ProjectWorkflowOutboxService projectWorkflowOutboxService;
    private final ProjectStorageAssetService projectStorageAssetService;
    private final ProductEventRecorder productEventRecorder;
    private final CreditService creditService;
    private final CreditCostPolicy creditCostPolicy;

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
        validateSingleBenchmarkContentUrl(projectId, normalizedSourceUrl, platformType);

        BenchmarkSubmission submission = BenchmarkSubmission.create(
                projectId,
                request.sourceUrl().trim(),
                normalizedSourceUrl,
                platformType
        );
        benchmarkSubmissionRepository.save(submission);
        creditService.deductCredit(
                userId,
                creditCostPolicy.maxAnalysisCost(),
                "벤치마크 분석 시작 (3분 이하 선차감)",
                submission.getBenchmarkSubmissionId()
        );

        BenchmarkAnalysis reusableAnalysis = findReusableAnalysis(normalizedSourceUrl).orElse(null);
        if (reusableAnalysis != null) {
            BenchmarkAnalysis clonedAnalysis = cloneCachedBenchmarkAnalysis(projectId, submission, reusableAnalysis);
            benchmarkAnalysisRepository.save(clonedAnalysis);

            BenchmarkAnalysisView benchmarkAnalysisView = benchmarkAnalysisViewRepository.findById(projectId)
                    .orElseGet(() -> BenchmarkAnalysisView.create(projectId));
            benchmarkAnalysisView.update(clonedAnalysis);
            benchmarkAnalysisViewRepository.save(benchmarkAnalysisView);

            submission.updateStatus(BenchmarkSubmissionStatus.COMPLETED);
            settleAnalysisCredit(project.getUserId(), submission, reusableAnalysis.getAnalysisRawPayload());
            benchmarkSubmissionRepository.save(submission);

            project.cacheBenchmarkUrl(normalizedSourceUrl);
            project.updateStatus(ProjectStatus.INTAKE_READY, ProjectCurrentStep.INTAKE_FORM);
            projectRepository.save(project);

            ProjectView cachedProjectView = projectViewRepository.findById(projectId)
                    .orElseGet(() -> ProjectView.from(project));
            cachedProjectView.syncFromProject(project);
            cachedProjectView.clearFailure();
            cachedProjectView.updateSummaries(null, null, "동일 URL의 기존 분석 결과를 불러왔습니다. 기획 프리세팅을 입력해 주세요.");
            projectViewRepository.save(cachedProjectView);

            projectEventRepository.save(ProjectEvent.create(
                    projectId,
                    ProjectEventType.BENCHMARK_ANALYSIS_COMPLETED,
                    "기존 벤치마크 분석 결과를 재사용했습니다.",
                    Map.of(
                            "benchmarkAnalysisId", clonedAnalysis.getBenchmarkAnalysisId().toString(),
                            "sourceBenchmarkAnalysisId", reusableAnalysis.getBenchmarkAnalysisId().toString(),
                            "analysisVersion", clonedAnalysis.getAnalysisVersion(),
                            "cacheTtlDays", BENCHMARK_CACHE_TTL.toDays(),
                            "cacheHit", true
                    )
            ));
            productEventRecorder.recordProjectEvent(
                    "benchmark:analysis_complete",
                    userId,
                    projectId,
                    project.getCurrentStep().name(),
                    project.getCategory() != null ? project.getCategory().canonicalName() : null,
                    Map.of(
                            "source_type", platformType.name(),
                            "source_domain", safeHost(normalizedSourceUrl),
                            "cache_hit", true,
                            "analysis_version", clonedAnalysis.getAnalysisVersion()
                    )
            );

            log.info("벤치마크 캐시 재사용 완료: project_id={} benchmark_submission_id={} analysis_version={} ttl_days={} source_analysis_id={} cloned_analysis_id={}",
                    projectId,
                    submission.getBenchmarkSubmissionId(),
                    reusableAnalysis.getAnalysisVersion(),
                    BENCHMARK_CACHE_TTL.toDays(),
                    reusableAnalysis.getBenchmarkAnalysisId(),
                    clonedAnalysis.getBenchmarkAnalysisId());

            return BenchmarkSubmissionResponse.from(
                    projectId,
                    project.getStatus().name(),
                    project.getCurrentStep().name(),
                    submission
            );
        }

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
                        "platformType", platformType.name()
                )
        ));
        productEventRecorder.recordProjectEvent(
                "benchmark:source_submit",
                userId,
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of(
                        "source_type", platformType.name(),
                        "source_domain", safeHost(normalizedSourceUrl),
                        "cache_hit", false
                )
        );

        ProjectWorkflowSubmitBenchmarkSignal benchmarkSignal = new ProjectWorkflowSubmitBenchmarkSignal(
                projectId,
                submission.getBenchmarkSubmissionId(),
                request.sourceUrl().trim(),
                normalizedSourceUrl,
                platformType.name()
        );
        projectWorkflowOutboxService.enqueue(benchmarkSignal);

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
                    "벤치마크 분석 조회 완료: project_id={} benchmark_submission_id={} analysis_status={} ready_for_intake={} pending=true",
                    projectId,
                    pendingResponse.benchmarkSubmissionId(),
                    pendingResponse.analysisStatus(),
                    pendingResponse.readyForIntake()
            );
            return pendingResponse;
        }

        Map<String, Object> enrichedAnalysisRawPayload = enrichBenchmarkAssetUrls(
                analysis.getAnalysisRawPayload(),
                project.getUserId(),
                projectId
        );
        BenchmarkAnalysisResponse response = BenchmarkAnalysisResponse.from(
                projectId,
                submission,
                analysis,
                project.getStatus().name(),
                project.getCurrentStep().name(),
                enrichedAnalysisRawPayload
        );
        Map<String, Object> analysisRawPayload = copyMap(response.analysisRawPayload());
        Map<String, Object> normalizedTabs = nestedMap(response.normalizedAnalysisTabs());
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

    public BenchmarkSceneTranscriptsResponse getBenchmarkSceneTranscripts(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);

        BenchmarkSubmission submission = benchmarkSubmissionRepository.findTopByProjectIdOrderBySubmittedAtDesc(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "아직 제출된 벤치마크가 없습니다."));

        BenchmarkAnalysis analysis = benchmarkAnalysisRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .orElse(null);

        if (analysis == null || analysis.getStatus() != BenchmarkAnalysisStatus.COMPLETED) {
            return new BenchmarkSceneTranscriptsResponse(
                    projectId,
                    submission.getBenchmarkSubmissionId(),
                    analysis != null ? analysis.getBenchmarkAnalysisId() : null,
                    submission.getStatus().name(),
                    analysis != null ? analysis.getStatus().name() : BenchmarkAnalysisResponse.pending(
                            projectId,
                            submission,
                            project.getStatus().name(),
                            project.getCurrentStep().name()
                    ).analysisStatus(),
                    analysis != null ? analysis.getAnalysisVersion() : null,
                    submission.getSourceUrl(),
                    submission.getNormalizedSourceUrl(),
                    submission.getPlatformType().name(),
                    null,
                    false,
                    SCENE_TRANSCRIPTS_PENDING,
                    0,
                    null,
                    null,
                    null,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of()
            );
        }

        Map<String, Object> rawPayload = copyMap(analysis.getAnalysisRawPayload());
        Map<String, Object> aggregate = copyMap(rawPayload.get("benchmark_scene_transcripts"));
        ParsedScriptTracks scriptTracks = parseScriptTracks(rawPayload);
        if (!scriptTracks.available()) {
            return new BenchmarkSceneTranscriptsResponse(
                    projectId,
                    submission.getBenchmarkSubmissionId(),
                    analysis.getBenchmarkAnalysisId(),
                    submission.getStatus().name(),
                    analysis.getStatus().name(),
                    analysis.getAnalysisVersion(),
                    submission.getSourceUrl(),
                    submission.getNormalizedSourceUrl(),
                    submission.getPlatformType().name(),
                    firstText(aggregate.get("language")),
                    false,
                    SCENE_TRANSCRIPTS_MISSING,
                    0,
                    totalDurationSec(rawPayload, List.of()),
                    scriptTracks.transcriptMode(),
                    null,
                    List.of(),
                    List.of(),
                    List.of(),
                    List.of()
            );
        }

        List<BenchmarkSceneTranscriptItemResponse> scenes = extractSceneTranscripts(rawPayload);
        if (scenes.isEmpty()) {
            return new BenchmarkSceneTranscriptsResponse(
                    projectId,
                    submission.getBenchmarkSubmissionId(),
                    analysis.getBenchmarkAnalysisId(),
                    submission.getStatus().name(),
                    analysis.getStatus().name(),
                    analysis.getAnalysisVersion(),
                    submission.getSourceUrl(),
                    submission.getNormalizedSourceUrl(),
                    submission.getPlatformType().name(),
                    firstText(aggregate.get("language"), "ko"),
                    true,
                    null,
                    0,
                    totalDurationSec(rawPayload, List.of()),
                    scriptTracks.transcriptMode(),
                    scriptTracks.version(),
                    scriptTracks.fixedOverlays(),
                    scriptTracks.narrationSegments(),
                    scriptTracks.screenTextEvents(),
                    List.of()
            );
        }

        return new BenchmarkSceneTranscriptsResponse(
                projectId,
                submission.getBenchmarkSubmissionId(),
                analysis.getBenchmarkAnalysisId(),
                submission.getStatus().name(),
                analysis.getStatus().name(),
                analysis.getAnalysisVersion(),
                submission.getSourceUrl(),
                submission.getNormalizedSourceUrl(),
                submission.getPlatformType().name(),
                firstText(aggregate.get("language"), "ko"),
                true,
                null,
                scenes.size(),
                totalDurationSec(rawPayload, scenes),
                scriptTracks.transcriptMode(),
                scriptTracks.version(),
                scriptTracks.fixedOverlays(),
                scriptTracks.narrationSegments(),
                scriptTracks.screenTextEvents(),
                scenes
        );
    }

    private Map<String, Object> enrichBenchmarkAssetUrls(
            Map<String, Object> analysisRawPayload,
            UUID userId,
            UUID projectId
    ) {
        Map<String, Object> result = copyMap(analysisRawPayload);
        Map<String, Object> normalizedTabs = copyMap(result.get("normalized_analysis_tabs"));
        refreshThumbnailSignedUrl(result, normalizedTabs, userId, projectId);
        refreshSourceVideoSignedUrl(result, normalizedTabs, userId, projectId);
        if (!normalizedTabs.isEmpty()) {
            result.put("normalized_analysis_tabs", normalizedTabs);
        }
        return result;
    }

    private void refreshThumbnailSignedUrl(
            Map<String, Object> rawPayload,
            Map<String, Object> normalizedTabs,
            UUID userId,
            UUID projectId
    ) {
        if (normalizedTabs.isEmpty()) {
            return;
        }

        Map<String, Object> thumbnail = copyMap(normalizedTabs.get("thumbnail"));
        Map<String, Object> source = copyMap(normalizedTabs.get("source"));
        Map<String, Object> metadata = copyMap(source.get("metadata"));
        String storageKey = firstText(
                thumbnail.get("storageKey"),
                thumbnail.get("storage_key"),
                metadata.get("thumbnail_storage_key"),
                nestedValue(rawPayload, "benchmark_assets", "thumbnail", "storage_key"),
                nestedValue(rawPayload, "benchmark_assets", "thumbnail", "storageKey")
        );
        if (!isAllowedProjectStorageKey(storageKey, userId, projectId)) {
            return;
        }

        String signedUrl = projectStorageAssetService.createSignedAssetUrl(storageKey);
        if (!hasText(signedUrl)) {
            return;
        }

        thumbnail.put("storageKey", storageKey);
        thumbnail.put("imageUrl", signedUrl);
        metadata.put("thumbnail_storage_key", storageKey);
        metadata.put("thumbnail_url", signedUrl);
        source.put("metadata", metadata);
        normalizedTabs.put("source", source);
        normalizedTabs.put("thumbnail", thumbnail);
    }

    private void refreshSourceVideoSignedUrl(
            Map<String, Object> rawPayload,
            Map<String, Object> normalizedTabs,
            UUID userId,
            UUID projectId
    ) {
        Map<String, Object> source = copyMap(normalizedTabs.get("source"));
        Map<String, Object> video = copyMap(source.get("video"));
        Map<String, Object> sourceAsset = copyMap(rawPayload.get("source_asset"));
        String storageKey = firstText(
                video.get("storage_key"),
                video.get("storageKey"),
                sourceAsset.get("storage_key"),
                sourceAsset.get("storageKey"),
                nestedValue(rawPayload, "benchmark_assets", "source_video", "storage_key"),
                nestedValue(rawPayload, "benchmark_assets", "source_video", "storageKey")
        );
        if (!isAllowedProjectStorageKey(storageKey, userId, projectId)) {
            return;
        }

        String signedUrl = projectStorageAssetService.createSignedAssetUrl(storageKey);
        if (!hasText(signedUrl)) {
            return;
        }

        String status = firstText(video.get("status"), sourceAsset.get("status"), "ready");
        video.put("storage_key", storageKey);
        video.put("storageKey", storageKey);
        video.put("status", status);
        video.put("public_url", signedUrl);
        source.put("video", video);
        normalizedTabs.put("source", source);

        sourceAsset.put("storage_key", storageKey);
        sourceAsset.put("storageKey", storageKey);
        sourceAsset.put("status", status);
        sourceAsset.put("public_url", signedUrl);
        rawPayload.put("source_asset", sourceAsset);
    }

    private boolean isAllowedProjectStorageKey(String storageKey, UUID userId, UUID projectId) {
        if (!hasText(storageKey)) {
            return false;
        }
        String normalized = storageKey.trim().replace('\\', '/');
        if (normalized.startsWith("/") || normalized.contains("..")) {
            return false;
        }
        String projectPrefix = "users/" + userId + "/projects/" + projectId + "/";
        return normalized.startsWith(projectPrefix);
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

    private Optional<BenchmarkAnalysis> findReusableAnalysis(String normalizedSourceUrl) {
        log.debug("벤치마크 캐시 재사용 비활성화: normalized_source_url={}", normalizedSourceUrl);
        return Optional.empty();
    }

    private BenchmarkAnalysis cloneCachedBenchmarkAnalysis(
            UUID projectId,
            BenchmarkSubmission submission,
            BenchmarkAnalysis source
    ) {
        Map<String, Object> rawPayload = copyMap(source.getAnalysisRawPayload());
        removeCachedProjectScopedAssetPointers(rawPayload);
        rawPayload.put("benchmark_cache", Map.of(
                "cache_hit", true,
                "cache_key_version", CURRENT_BENCHMARK_ANALYSIS_VERSION,
                "cache_ttl_days", BENCHMARK_CACHE_TTL.toDays(),
                "source_project_id", source.getProjectId().toString(),
                "source_benchmark_analysis_id", source.getBenchmarkAnalysisId().toString()
        ));
        return BenchmarkAnalysis.builder()
                .benchmarkAnalysisId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkSubmissionId(submission.getBenchmarkSubmissionId())
                .benchmarkAssetId(source.getBenchmarkAssetId())
                .analysisVersion(source.getAnalysisVersion())
                .status(BenchmarkAnalysisStatus.COMPLETED)
                .videoTypeGuess(source.getVideoTypeGuess())
                .hookSummary(source.getHookSummary())
                .editPace(source.getEditPace())
                .subtitleStyleSummary(source.getSubtitleStyleSummary())
                .narrationStyleSummary(source.getNarrationStyleSummary())
                .persuasionStructureSummary(source.getPersuasionStructureSummary())
                .targetAudienceGuess(source.getTargetAudienceGuess())
                .adaptableElements(normalizeStringList(source.getAdaptableElements()))
                .doNotCopyElements(normalizeStringList(source.getDoNotCopyElements()))
                .benchmarkProfile(copyMap(source.getBenchmarkProfile()))
                .benchmarkDna(copyMap(source.getBenchmarkDna()))
                .riskReport(copyMap(source.getRiskReport()))
                .analysisRawPayload(rawPayload)
                .completedAt(LocalDateTime.now())
                .build();
    }

    private void removeCachedProjectScopedAssetPointers(Map<String, Object> rawPayload) {
        Map<String, Object> normalizedTabs = copyMap(rawPayload.get("normalized_analysis_tabs"));
        Map<String, Object> sourceAsset = copyMap(rawPayload.get("source_asset"));
        sourceAsset.remove("public_url");
        sourceAsset.remove("publicUrl");
        sourceAsset.remove("storageKey");
        sourceAsset.remove("storage_key");
        if (!normalizedTabs.isEmpty()) {
            Map<String, Object> thumbnail = copyMap(normalizedTabs.get("thumbnail"));
            Map<String, Object> source = copyMap(normalizedTabs.get("source"));
            Map<String, Object> metadata = copyMap(source.get("metadata"));
            Map<String, Object> video = copyMap(source.get("video"));

            thumbnail.remove("imageUrl");
            thumbnail.remove("storageKey");
            thumbnail.remove("storage_key");
            metadata.remove("thumbnail_url");
            metadata.remove("thumbnail_storage_key");
            video.remove("public_url");
            video.remove("publicUrl");
            video.remove("storageKey");
            video.remove("storage_key");
            source.put("metadata", metadata);
            source.put("video", video);
            normalizedTabs.put("source", source);
            normalizedTabs.put("thumbnail", thumbnail);
            rawPayload.put("normalized_analysis_tabs", normalizedTabs);
        }
        if (sourceAsset.isEmpty()) {
            rawPayload.remove("source_asset");
        } else {
            rawPayload.put("source_asset", sourceAsset);
        }
        rawPayload.remove("benchmark_assets");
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
        String host = safeLower(uri.getHost());

        if (isHostOrSubdomain(host, "youtube.com") || isHostOrSubdomain(host, "youtu.be")) {
            return BenchmarkPlatformType.YOUTUBE;
        }
        if (isHostOrSubdomain(host, "instagram.com")) {
            return BenchmarkPlatformType.INSTAGRAM;
        }
        if (isHostOrSubdomain(host, "tiktok.com")) {
            return BenchmarkPlatformType.TIKTOK;
        }
        return BenchmarkPlatformType.OTHER;
    }

    private void validateSingleBenchmarkContentUrl(
            UUID projectId,
            String normalizedUrl,
            BenchmarkPlatformType platformType
    ) {
        if (platformType == BenchmarkPlatformType.FIXTURE) {
            return;
        }
        URI uri = URI.create(normalizedUrl);
        boolean valid = switch (platformType) {
            case YOUTUBE -> hasYoutubeVideoId(uri);
            case INSTAGRAM -> hasInstagramContentId(uri);
            case TIKTOK -> hasTiktokContentId(uri);
            default -> false;
        };
        if (valid) {
            return;
        }
        log.warn(
                "benchmark source URL rejected: project_id={} platform_type={} failure_category=benchmark_source_invalid_url_type normalized_source_url={}",
                projectId,
                platformType,
                normalizedUrl
        );
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "채널 URL이 아니라 분석할 개별 영상 URL을 입력해 주세요.");
    }

    private boolean hasYoutubeVideoId(URI uri) {
        String host = safeLower(uri.getHost());
        List<String> segments = pathSegments(uri);
        if (!isHostOrSubdomain(host, "youtube.com") && !isHostOrSubdomain(host, "youtu.be")) {
            return false;
        }
        if (isHostOrSubdomain(host, "youtu.be")) {
            return !segments.isEmpty() && hasText(segments.get(0)) && !segments.get(0).startsWith("@");
        }
        if (segments.isEmpty()) {
            return false;
        }
        String first = segments.get(0).toLowerCase(Locale.ROOT);
        if (Set.of("@", "channel", "c", "user", "playlist", "results", "feed").contains(first)
                || first.startsWith("@")) {
            return false;
        }
        if ("watch".equals(first)) {
            return hasText(queryParam(uri.getRawQuery(), "v"));
        }
        if (Set.of("shorts", "live", "embed", "v").contains(first)) {
            return segments.size() >= 2 && hasText(segments.get(1)) && !segments.get(1).startsWith("@");
        }
        return false;
    }

    private boolean hasInstagramContentId(URI uri) {
        if (!isHostOrSubdomain(safeLower(uri.getHost()), "instagram.com")) {
            return false;
        }
        List<String> segments = pathSegments(uri);
        if (segments.size() < 2) {
            return false;
        }
        String first = segments.get(0).toLowerCase(Locale.ROOT);
        return Set.of("reel", "reels", "p", "tv").contains(first) && hasText(segments.get(1));
    }

    private boolean hasTiktokContentId(URI uri) {
        String host = safeLower(uri.getHost());
        if (!isHostOrSubdomain(host, "tiktok.com")) {
            return false;
        }
        List<String> segments = pathSegments(uri);
        if (segments.isEmpty()) {
            return false;
        }
        if (host.equals("vm.tiktok.com") || host.equals("vt.tiktok.com")) {
            return hasText(segments.get(0));
        }
        if (segments.size() >= 3
                && segments.get(0).startsWith("@")
                && "video".equalsIgnoreCase(segments.get(1))
                && hasText(segments.get(2))) {
            return true;
        }
        return segments.size() >= 2
                && "t".equalsIgnoreCase(segments.get(0))
                && hasText(segments.get(1));
    }

    private List<String> pathSegments(URI uri) {
        String path = uri.getPath();
        if (path == null || path.isBlank() || "/".equals(path)) {
            return List.of();
        }
        List<String> segments = new ArrayList<>();
        for (String segment : path.split("/")) {
            if (hasText(segment)) {
                segments.add(segment.trim());
            }
        }
        return segments;
    }

    private String queryParam(String query, String key) {
        if (!hasText(query)) {
            return "";
        }
        for (String part : query.split("&")) {
            int separator = part.indexOf('=');
            String name = separator >= 0 ? part.substring(0, separator) : part;
            if (key.equals(name)) {
                return separator >= 0 ? part.substring(separator + 1).trim() : "";
            }
        }
        return "";
    }

    private String safeLower(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private boolean isHostOrSubdomain(String host, String domain) {
        return host.equals(domain) || host.endsWith("." + domain);
    }

    private String safeHost(String normalizedUrl) {
        try {
            String host = URI.create(normalizedUrl).getHost();
            return host == null ? "" : host.toLowerCase(Locale.ROOT);
        } catch (RuntimeException ignored) {
            return "";
        }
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

    private String trimToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private ParsedScriptTracks parseScriptTracks(Map<String, Object> rawPayload) {
        Object raw = rawPayload.get("benchmark_script_tracks");
        if (!(raw instanceof Map<?, ?>)) {
            return ParsedScriptTracks.unavailable();
        }

        Map<String, Object> tracks = copyMap(raw);
        if (!SCRIPT_TRACKS_V1.equals(firstText(tracks.get("version")))) {
            return ParsedScriptTracks.unavailable();
        }

        List<BenchmarkFixedOverlayResponse> fixedOverlays = parseFixedOverlays(tracks.get("fixed_overlays"));
        List<BenchmarkScriptTrackSegmentResponse> narrationSegments = parseScriptTrackSegments(
                tracks.get("narration_segments")
        );
        List<BenchmarkScriptTrackSegmentResponse> screenTextEvents = parseScriptTrackSegments(
                tracks.get("screen_text_events")
        );
        if (fixedOverlays == null || narrationSegments == null || screenTextEvents == null) {
            return ParsedScriptTracks.unavailable();
        }
        return new ParsedScriptTracks(
                true,
                SCRIPT_TRACKS_V1,
                firstText(tracks.get("transcript_mode")),
                fixedOverlays,
                narrationSegments,
                screenTextEvents
        );
    }

    private List<BenchmarkFixedOverlayResponse> parseFixedOverlays(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return null;
        }
        List<BenchmarkFixedOverlayResponse> result = new ArrayList<>();
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?>)) {
                return null;
            }
            Map<String, Object> overlay = copyMap(item);
            String id = firstText(overlay.get("id"));
            String type = firstText(overlay.get("type"));
            String text = firstText(overlay.get("text"));
            Double firstSeenSec = doubleValue(overlay.get("first_seen_sec"));
            List<Double> appearanceStartSecs = parseDoubleList(overlay.get("appearance_start_secs"));
            List<String> sourceUnitIds = parseTextList(overlay.get("source_unit_ids"));
            if (!hasText(id)
                    || !hasText(type)
                    || !hasText(text)
                    || firstSeenSec == null
                    || firstSeenSec < 0
                    || appearanceStartSecs == null
                    || appearanceStartSecs.isEmpty()
                    || sourceUnitIds == null
                    || sourceUnitIds.isEmpty()) {
                return null;
            }
            result.add(new BenchmarkFixedOverlayResponse(
                    id,
                    type,
                    text,
                    firstSeenSec,
                    appearanceStartSecs,
                    sourceUnitIds
            ));
        }
        return result;
    }

    private List<BenchmarkScriptTrackSegmentResponse> parseScriptTrackSegments(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return null;
        }
        List<BenchmarkScriptTrackSegmentResponse> result = new ArrayList<>();
        for (Object item : collection) {
            if (!(item instanceof Map<?, ?>)) {
                return null;
            }
            Map<String, Object> segment = copyMap(item);
            String id = firstText(segment.get("id"));
            Double startTimeSec = doubleValue(segment.get("start_time_sec"));
            Double endTimeSec = doubleValue(segment.get("end_time_sec"));
            String text = firstText(segment.get("text"));
            String confidence = firstText(segment.get("confidence"));
            List<String> sourceUnitIds = parseTextList(segment.get("source_unit_ids"));
            if (!hasText(id)
                    || startTimeSec == null
                    || endTimeSec == null
                    || startTimeSec < 0
                    || endTimeSec < 0
                    || endTimeSec < startTimeSec
                    || !hasText(text)
                    || !hasText(confidence)
                    || sourceUnitIds == null
                    || sourceUnitIds.isEmpty()) {
                return null;
            }
            result.add(new BenchmarkScriptTrackSegmentResponse(
                    id,
                    startTimeSec,
                    endTimeSec,
                    text,
                    sourceUnitIds,
                    confidence
            ));
        }
        return result;
    }

    private List<Double> parseDoubleList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return null;
        }
        List<Double> result = new ArrayList<>();
        for (Object value : collection) {
            Double parsed = doubleValue(value);
            if (parsed == null || parsed < 0) {
                return null;
            }
            result.add(parsed);
        }
        return result;
    }

    private List<String> parseTextList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return null;
        }
        List<String> result = new ArrayList<>();
        for (Object value : collection) {
            if (!hasText(value)) {
                return null;
            }
            result.add(value.toString().trim());
        }
        return result;
    }

    private record ParsedScriptTracks(
            boolean available,
            String version,
            String transcriptMode,
            List<BenchmarkFixedOverlayResponse> fixedOverlays,
            List<BenchmarkScriptTrackSegmentResponse> narrationSegments,
            List<BenchmarkScriptTrackSegmentResponse> screenTextEvents
    ) {
        private static ParsedScriptTracks unavailable() {
            return new ParsedScriptTracks(false, null, null, List.of(), List.of(), List.of());
        }
    }

    private List<BenchmarkSceneTranscriptItemResponse> extractSceneTranscripts(Map<String, Object> rawPayload) {
        List<BenchmarkSceneTranscriptItemResponse> aggregateScenes = extractAggregateSceneTranscripts(rawPayload);
        if (!aggregateScenes.isEmpty()) {
            return aggregateScenes;
        }
        return extractNormalizedSceneTranscripts(rawPayload);
    }

    private List<BenchmarkSceneTranscriptItemResponse> extractNormalizedSceneTranscripts(Map<String, Object> rawPayload) {
        Map<String, Object> structure = copyMap(nestedValue(rawPayload, "normalized_analysis_tabs", "structure"));
        List<BenchmarkSceneTranscriptItemResponse> result = new ArrayList<>();
        for (Map<String, Object> scene : mapList(structure.get("scenes"))) {
            Map<String, Object> transcript = copyMap(scene.get("scene_transcript"));
            if (transcript.isEmpty()) {
                continue;
            }
            result.add(toSceneTranscriptResponse(scene, transcript));
        }
        return result;
    }

    private List<BenchmarkSceneTranscriptItemResponse> extractAggregateSceneTranscripts(Map<String, Object> rawPayload) {
        Map<String, Object> aggregate = copyMap(rawPayload.get("benchmark_scene_transcripts"));
        List<BenchmarkSceneTranscriptItemResponse> result = new ArrayList<>();
        for (Map<String, Object> scene : mapList(aggregate.get("scenes"))) {
            result.add(toSceneTranscriptResponse(scene, scene));
        }
        return result;
    }

    private BenchmarkSceneTranscriptItemResponse toSceneTranscriptResponse(
            Map<String, Object> scene,
            Map<String, Object> transcript
    ) {
        String spokenTranscript = firstText(
                transcript.get("spoken_transcript"),
                transcript.get("spokenTranscript")
        );
        String speechRecognitionTranscript = firstText(
                transcript.get("speech_recognition_transcript"),
                transcript.get("speechRecognitionTranscript")
        );
        List<Map<String, Object>> speechRecognitionEvidence = mapList(firstPresent(
                transcript.get("speech_recognition_evidence"),
                transcript.get("speechRecognitionEvidence")
        ));
        Boolean spokenTranscriptInference = booleanValue(
                transcript.get("spoken_transcript_inference"),
                transcript.get("spokenTranscriptInference")
        );
        String spokenTranscriptInferenceReason = firstText(
                transcript.get("spoken_transcript_inference_reason"),
                transcript.get("spokenTranscriptInferenceReason")
        );
        Boolean spokenTranscriptInaccurate = booleanValue(
                transcript.get("spoken_transcript_inaccurate"),
                transcript.get("spokenTranscriptInaccurate")
        );
        String spokenTranscriptInaccurateReason = firstText(
                transcript.get("spoken_transcript_inaccurate_reason"),
                transcript.get("spokenTranscriptInaccurateReason")
        );
        List<String> onScreenText = stringList(firstText(
                transcript.get("on_screen_text"),
                transcript.get("onScreenText")
        ));
        if (onScreenText.isEmpty()) {
            onScreenText = stringList(transcript.get("on_screen_text"));
        }
        if (onScreenText.isEmpty()) {
            onScreenText = stringList(transcript.get("onScreenText"));
        }
        List<String> overlayText = stringList(firstText(
                transcript.get("overlay_text"),
                transcript.get("overlayText")
        ));
        if (overlayText.isEmpty()) {
            overlayText = stringList(transcript.get("overlay_text"));
        }
        if (overlayText.isEmpty()) {
            overlayText = stringList(transcript.get("overlayText"));
        }
        String displayScript = firstText(
                transcript.get("display_script"),
                transcript.get("displayScript")
        );
        String displayScriptSource = normalizeDisplayScriptSource(firstText(
                transcript.get("display_script_source"),
                transcript.get("displayScriptSource")
        ));
        if (!hasText(displayScriptSource)) {
            displayScriptSource = displayScriptSourceFor(spokenTranscript, onScreenText);
        }
        if (!hasText(displayScript)) {
            displayScript = displayScriptFor(displayScriptSource, spokenTranscript, onScreenText);
        }
        displayScript = removeOverlayText(displayScript, overlayText);
        String scriptSource = firstText(transcript.get("script_source"), transcript.get("scriptSource"));
        return new BenchmarkSceneTranscriptItemResponse(
                intValue(firstText(scene.get("scene_number"), scene.get("sceneNumber"))),
                firstText(scene.get("scene_role"), scene.get("sceneRole")),
                firstText(scene.get("time_range"), scene.get("timeRange")),
                doubleValue(firstText(scene.get("start_time_sec"), scene.get("startTimeSec"))),
                doubleValue(firstText(scene.get("end_time_sec"), scene.get("endTimeSec"))),
                doubleValue(firstText(scene.get("duration_sec"), scene.get("durationSec"))),
                firstText(scene.get("visual_summary"), scene.get("visualSummary")),
                spokenTranscript,
                spokenTranscriptInference,
                spokenTranscriptInferenceReason,
                spokenTranscriptInaccurate,
                spokenTranscriptInaccurateReason,
                speechRecognitionTranscript,
                speechRecognitionEvidence,
                onScreenText,
                overlayText,
                displayScript,
                displayScriptSource,
                scriptSource,
                normalizeTranscriptAvailability(firstText(
                        transcript.get("transcript_availability"),
                        transcript.get("transcriptAvailability")
                )),
                normalizeTranscriptConfidence(firstText(transcript.get("confidence"))),
                firstText(transcript.get("notes"))
        );
    }

    private Double totalDurationSec(
            Map<String, Object> rawPayload,
            List<BenchmarkSceneTranscriptItemResponse> scenes
    ) {
        Double explicit = doubleValue(
                firstText(
                        nestedValue(rawPayload, "normalized_analysis_tabs", "source", "metadata", "duration_sec"),
                        nestedValue(rawPayload, "scene_pacing_metrics", "duration_sec")
                )
        );
        if (explicit != null && explicit > 0) {
            return explicit;
        }
        double sum = scenes.stream()
                .map(BenchmarkSceneTranscriptItemResponse::durationSec)
                .filter(value -> value != null && value > 0)
                .mapToDouble(Double::doubleValue)
                .sum();
        return sum > 0 ? sum : null;
    }

    private void settleAnalysisCredit(
            UUID userId,
            BenchmarkSubmission submission,
            Map<String, Object> rawPayload
    ) {
        Map<String, Object> safePayload = rawPayload != null ? rawPayload : Map.of();
        Double durationSec = totalDurationSec(safePayload, extractSceneTranscripts(safePayload));
        CreditTier tier = creditCostPolicy.tierForDurationSec(durationSec);
        if (tier == null) {
            tier = CreditTier.THREE_MINUTE;
        }
        long actualCost = creditCostPolicy.analysisCost(tier);
        submission.updateCreditSettlement(durationSec, tier.name(), actualCost);
        creditService.settleCredit(submission.getBenchmarkSubmissionId(), actualCost);
    }

    private String transcriptMode(Map<String, Object> rawPayload) {
        return trimToNull(firstText(
                nestedValue(rawPayload, "token_probe", "transcript_extraction", "pipeline_route"),
                nestedValue(rawPayload, "tokenProbe", "transcriptExtraction", "pipelineRoute")
        ));
    }

    private List<Map<String, Object>> mapList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : collection) {
            Map<String, Object> map = copyMap(item);
            if (!map.isEmpty()) {
                result.add(map);
            }
        }
        return result;
    }

    private String displayScriptSourceFor(String spokenTranscript, List<String> onScreenText) {
        if (hasText(spokenTranscript)) {
            return "narration";
        }
        if (!onScreenText.isEmpty()) {
            return "subtitle";
        }
        return "none";
    }

    private String displayScriptFor(String displayScriptSource, String spokenTranscript, List<String> onScreenText) {
        if ("narration".equalsIgnoreCase(displayScriptSource) && hasText(spokenTranscript)) {
            return spokenTranscript.trim();
        }
        if ("subtitle".equalsIgnoreCase(displayScriptSource) && !onScreenText.isEmpty()) {
            return String.join(" / ", onScreenText);
        }
        if ("mixed".equalsIgnoreCase(displayScriptSource) && hasText(spokenTranscript) && !onScreenText.isEmpty()) {
            return spokenTranscript.trim() + " / " + String.join(" / ", onScreenText);
        }
        return "";
    }

    private String removeOverlayText(String value, List<String> overlayText) {
        if (!hasText(value) || overlayText.isEmpty()) {
            return hasText(value) ? value.trim() : "";
        }
        String result = value.trim();
        for (String overlay : overlayText) {
            if (!hasText(overlay)) {
                continue;
            }
            String target = overlay.trim();
            String normalizedResult = normalizedCompareText(result);
            String normalizedTarget = normalizedCompareText(target);
            if (!hasText(normalizedTarget)) {
                continue;
            }
            if (normalizedResult.equals(normalizedTarget)) {
                return "";
            }
            if (!normalizedResult.contains(normalizedTarget)) {
                continue;
            }
            result = result.replace(target, " ");
        }
        return cleanRemovedOverlaySpacing(result);
    }

    private String cleanRemovedOverlaySpacing(String value) {
        return value.trim()
                .replaceAll("\\s+", " ")
                .replaceAll("\\s+([,.!?])", "$1")
                .replaceAll("^[,./!?·:;~\\s]+", "")
                .replaceAll("[,/·:;~\\s]+$", "")
                .trim();
    }

    private String normalizedCompareText(String value) {
        if (!hasText(value)) {
            return "";
        }
        StringBuilder builder = new StringBuilder();
        value.trim().toLowerCase(Locale.ROOT).codePoints()
                .filter(Character::isLetterOrDigit)
                .forEach(builder::appendCodePoint);
        return builder.toString();
    }

    private String normalizeDisplayScriptSource(String raw) {
        if (!hasText(raw)) {
            return "";
        }
        String value = raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "narration", "subtitle", "mixed", "none" -> value;
            default -> "";
        };
    }

    private List<String> stringList(Object raw) {
        if (!(raw instanceof Collection<?> collection)) {
            return List.of();
        }
        return collection.stream()
                .filter(this::hasText)
                .map(value -> value.toString().trim())
                .toList();
    }

    private String normalizeTranscriptAvailability(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (value) {
            case "PRESENT", "NO_SPEECH_OR_TEXT", "UNCLEAR" -> value;
            default -> "UNCLEAR";
        };
    }

    private String normalizeTranscriptConfidence(String raw) {
        String value = raw == null ? "" : raw.trim().toUpperCase(Locale.ROOT).replace('-', '_').replace(' ', '_');
        return switch (value) {
            case "OBSERVED", "PARTIAL", "UNAVAILABLE" -> value;
            default -> "UNAVAILABLE";
        };
    }

    private Double doubleValue(Object raw) {
        if (raw instanceof Number number) {
            return number.doubleValue();
        }
        if (raw != null && !raw.toString().isBlank()) {
            try {
                return Double.parseDouble(raw.toString());
            } catch (NumberFormatException ignored) {
                return null;
            }
        }
        return null;
    }

    private Map<String, Object> copyMap(Object source) {
        if (!(source instanceof Map<?, ?> sourceMap)) {
            return new LinkedHashMap<>();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        sourceMap.forEach((key, value) -> {
            if (key != null) {
                copy.put(key.toString(), value);
            }
        });
        return copy;
    }

    private String firstText(Object... values) {
        for (Object value : values) {
            if (hasText(value)) {
                return value.toString().trim();
            }
        }
        return "";
    }

    private Object firstPresent(Object... values) {
        for (Object value : values) {
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private Boolean booleanValue(Object... values) {
        for (Object value : values) {
            if (value instanceof Boolean bool) {
                return bool;
            }
            if (hasText(value)) {
                return Boolean.parseBoolean(value.toString().trim());
            }
        }
        return false;
    }

    private Object nestedValue(Map<String, Object> source, String... path) {
        Object current = source;
        for (String key : path) {
            if (!(current instanceof Map<?, ?> map)) {
                return null;
            }
            current = map.get(key);
        }
        return current;
    }

    private boolean hasText(Object value) {
        return value != null && !value.toString().trim().isEmpty();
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
