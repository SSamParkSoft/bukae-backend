package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkSubmission;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectPlatformType;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisOriginType;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import com.java.bukae.user.entity.plan.PlanResourceType;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
public class ReferenceHistoryLeafNormalizer {

    private static final Pattern YOUTUBE_ID = Pattern.compile("(?:shorts/|embed/|live/|v=)([A-Za-z0-9_-]{3,})");
    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final PlanAccessService planAccessService;

    public ReferenceAnalysis normalizeProjectBenchmark(
            Project project,
            BenchmarkSubmission submission,
            BenchmarkAnalysis analysis,
            UUID userId
    ) {
        if (project == null || submission == null || analysis == null
                || !userId.equals(project.getUserId())
                || !project.getProjectId().equals(analysis.getProjectId())
                || analysis.getStatus() != com.java.bukae.project.entity.BenchmarkAnalysisStatus.COMPLETED
                || !analysis.getBenchmarkSubmissionId().equals(submission.getBenchmarkSubmissionId())
                || !submission.getProjectId().equals(project.getProjectId())) {
            throw invalid("완료된 본인 benchmark leaf만 Common에 사용할 수 있습니다.");
        }
        if (submission.getSourceDurationSec() == null || submission.getSourceDurationSec() <= 0
                || submission.getSourceDurationSec() > 180) {
            throw invalid("benchmark duration이 올바르지 않습니다.");
        }
        ReferenceAnalysis snapshot = referenceAnalysisRepository
                .findByUserIdAndOriginTypeAndOriginProjectIdAndOriginBenchmarkAnalysisId(
                        userId, ReferenceAnalysisOriginType.PROJECT_BENCHMARK,
                        project.getProjectId(), analysis.getBenchmarkAnalysisId())
                .orElseGet(() -> referenceAnalysisRepository.save(ReferenceAnalysis.createProjectBenchmarkSnapshot(
                        userId,
                        UUID.randomUUID(),
                        project.getProjectId(),
                        analysis.getBenchmarkAnalysisId(),
                        requireText(submission.getSourceUrl(), "sourceUrl").trim(),
                        platform(submission, project),
                        platformVideoId(submission.getSourceUrl()),
                        StringUtils.hasText(project.getTitle()) ? project.getTitle().trim() : "Benchmark reference",
                        normalizeResult(submission, analysis, project),
                        submission.getSourceDurationSec(),
                        "project-benchmark:" + project.getProjectId() + ":" + analysis.getBenchmarkAnalysisId()
                )));
        planAccessService.inheritProAccess(userId,
                PlanResourceType.PROJECT, project.getProjectId(),
                PlanResourceType.REFERENCE_ANALYSIS, snapshot.getReferenceAnalysisId());
        return snapshot;
    }

    private Map<String, Object> normalizeResult(BenchmarkSubmission submission, BenchmarkAnalysis analysis, Project project) {
        Map<String, Object> raw = analysis.getAnalysisRawPayload() == null ? Map.of() : analysis.getAnalysisRawPayload();
        List<String> summary = summary3Lines(raw);
        List<Map<String, Object>> scenes = scenes(raw, submission.getSourceDurationSec());
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "reference_analysis.v1");
        result.put("videoSummary", new LinkedHashMap<>(Map.of(
                "content", summary.getFirst(),
                "flow", summary.get(1),
                "threeLineSummary", summary)));
        result.put("transcriptSegments", List.of());
        result.put("frameworkStages", canonicalStages(scenes));
        result.put("overallStyle", new LinkedHashMap<>(Map.of(
                "summary", "Benchmark reference style",
                "visualTone", "Reference visual tone",
                "editingRhythm", "Reference editing rhythm",
                "captionStrategy", "Reference caption strategy",
                "soundStrategy", "Reference sound strategy",
                "emotionalArc", "Reference emotional arc")));
        result.put("exportPrompt", "Preserve the benchmark reference scene flow.");
        return result;
    }

    private List<Map<String, Object>> canonicalStages(List<Map<String, Object>> scenes) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (int index = 0; index < scenes.size(); index++) {
            Map<String, Object> scene = scenes.get(index);
            Map<String, Object> style = new LinkedHashMap<>();
            style.put("camera", List.of());
            style.put("composition", List.of());
            style.put("editing", List.of());
            style.put("caption", List.of());
            style.put("bgm", List.of());
            style.put("soundEffects", List.of());
            style.put("emotion", List.of());
            Map<String, Object> stage = new LinkedHashMap<>();
            stage.put("id", "benchmark-stage-" + (index + 1));
            stage.put("name", "Scene " + (index + 1));
            stage.put("startSec", scene.get("startTimeSec"));
            stage.put("endSec", scene.get("endTimeSec"));
            stage.put("role", "reference");
            stage.put("contentSummary", StringUtils.hasText(String.valueOf(scene.get("label")))
                    ? String.valueOf(scene.get("label")) : "Reference scene " + (index + 1));
            stage.put("transcriptSegmentIds", List.of());
            stage.put("style", style);
            result.add(stage);
        }
        return result;
    }

    private List<String> summary3Lines(Map<String, Object> raw) {
        List<String> values = new ArrayList<>();
        appendStrings(values, raw.get("summary3Lines"));
        appendStrings(values, raw.get("hookSummary"));
        appendStrings(values, raw.get("persuasionStructureSummary"));
        appendStrings(values, raw.get("targetAudienceGuess"));
        Object evidence = nested(raw, "analysis_evidence_summary", "headline");
        appendStrings(values, evidence);
        values = values.stream().filter(StringUtils::hasText).map(String::trim).distinct().limit(3).toList();
        if (values.size() != 3) {
            throw invalid("benchmark summary3Lines를 3개로 정규화할 수 없습니다.");
        }
        return values;
    }

    private List<Map<String, Object>> scenes(Map<String, Object> raw, double durationSec) {
        Object candidate = nested(raw, "normalized_analysis_tabs", "structure", "scenes");
        if (!(candidate instanceof List<?>)) {
            candidate = nested(raw, "benchmark_breakdown", "scenes");
        }
        if (!(candidate instanceof List<?> list)) {
            throw invalid("benchmark scenes가 없습니다.");
        }
        List<Map<String, Object>> result = new ArrayList<>();
        double previousEnd = 0;
        for (Object value : list) {
            if (!(value instanceof Map<?, ?> source)) {
                throw invalid("benchmark scene 형식이 올바르지 않습니다.");
            }
            double start = number(source.get("start_time_sec"), source.get("startTimeSec"));
            double end = number(source.get("end_time_sec"), source.get("endTimeSec"));
            if (!Double.isFinite(start) || !Double.isFinite(end) || start < 0 || start >= end
                    || end > durationSec || start < previousEnd) {
                throw invalid("benchmark scene range가 올바르지 않습니다.");
            }
            previousEnd = end;
            String label = source.containsKey("label") ? String.valueOf(source.get("label")) : "";
            result.add(new LinkedHashMap<>(Map.of(
                    "startTimeSec", start,
                    "endTimeSec", end,
                    "label", label
            )));
        }
        return result;
    }

    private List<Map<String, Object>> frameworkSteps(List<Map<String, Object>> scenes, Map<String, Object> raw) {
        Object stored = raw.get("frameworkSteps");
        if (stored instanceof List<?> list) {
            List<Map<String, Object>> result = new ArrayList<>();
            for (Object value : list) {
                if (value instanceof Map<?, ?> map) {
                    result.add(new LinkedHashMap<>((Map<String, Object>) map));
                }
            }
            return result;
        }
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> scene : scenes) {
            result.add(new LinkedHashMap<>(Map.of(
                    "startTimeSec", scene.get("startTimeSec"),
                    "endTimeSec", scene.get("endTimeSec"),
                    "importantMoments", List.of(),
                    "techniques", Map.of("shooting", List.of(), "editing", List.of(), "captions", List.of(), "sound", List.of()),
                    "metricExplanations", List.of()
            )));
        }
        return result;
    }

    private Map<String, Object> style(Map<String, Object> raw) {
        Object value = raw.get("style");
        return value instanceof Map<?, ?> map ? new LinkedHashMap<>((Map<String, Object>) map) : Map.of();
    }

    private List<Object> lenses(Map<String, Object> raw) {
        Object stored = nested(raw, "stored_result", "lenses");
        if (!(stored instanceof List<?>)) stored = raw.get("lenses");
        if (!(stored instanceof List<?>)) stored = raw.get("analysis_lenses");
        return stored instanceof List<?> list ? new ArrayList<>(list) : List.of();
    }

    private String platform(BenchmarkSubmission submission, Project project) {
        if (submission.getPlatformType() != null) {
            return switch (submission.getPlatformType()) {
                case INSTAGRAM -> "INSTAGRAM";
                case YOUTUBE -> "YOUTUBE";
                case TIKTOK -> "TIKTOK";
                default -> throw invalid("지원하지 않는 benchmark platform입니다.");
            };
        }
        if (project != null && project.getPlatformType() != null) return project.getPlatformType().name();
        throw invalid("benchmark platform이 없습니다.");
    }

    private String platformVideoId(String sourceUrl) {
        try {
            URI uri = URI.create(sourceUrl.trim());
            String value = uri.getHost() != null && uri.getHost().contains("youtu")
                    ? YOUTUBE_ID.matcher(uri.getPath() + "?" + uri.getQuery()).results()
                    .findFirst().map(match -> match.group(1)).orElse(null)
                    : uri.getPath();
            if (StringUtils.hasText(value)) return value.replaceAll("^/|/$", "");
        } catch (RuntimeException ignored) {
        }
        throw invalid("benchmark source URL에서 platformVideoId를 찾을 수 없습니다.");
    }

    private Object nested(Map<String, Object> source, String... path) {
        Object current = source;
        for (String key : path) {
            if (!(current instanceof Map<?, ?> map)) return null;
            current = map.get(key);
        }
        return current;
    }

    private void appendStrings(List<String> target, Object value) {
        if (value instanceof List<?> list) list.forEach(item -> appendStrings(target, item));
        else if (value != null && StringUtils.hasText(String.valueOf(value))) target.add(String.valueOf(value).trim());
    }

    private double number(Object first, Object second) {
        Object value = first != null ? first : second;
        return value instanceof Number number ? number.doubleValue() : Double.NaN;
    }

    private String requireText(String value, String field) {
        if (!StringUtils.hasText(value)) throw invalid(field + "이 없습니다.");
        return value;
    }

    private BusinessException invalid(String message) {
        return new BusinessException(ErrorCode.INVALID_INPUT_VALUE, message);
    }
}
