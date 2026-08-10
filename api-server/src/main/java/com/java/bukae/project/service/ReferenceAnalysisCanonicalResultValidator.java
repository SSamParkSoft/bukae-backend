package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Closed-shape validator for the byte-level reference_analysis.v1 result.
 * It intentionally accepts only JSON-compatible Maps/Lists so the same guard
 * protects the Temporal boundary, persistence, Common leaves, and guide map.
 */
@Component
public class ReferenceAnalysisCanonicalResultValidator {

    private static final String SCHEMA_VERSION = "reference_analysis.v1";
    private static final Set<String> RESULT_KEYS = Set.of(
            "schemaVersion", "videoSummary", "transcriptSegments", "frameworkStages", "overallStyle", "exportPrompt");
    private static final Set<String> SUMMARY_KEYS = Set.of("content", "flow", "threeLineSummary");
    private static final Set<String> TRANSCRIPT_KEYS = Set.of("id", "startSec", "endSec", "text");
    private static final Set<String> STAGE_KEYS = Set.of(
            "id", "name", "startSec", "endSec", "role", "contentSummary", "transcriptSegmentIds", "style");
    private static final Set<String> STYLE_KEYS = Set.of(
            "camera", "composition", "editing", "caption", "bgm", "soundEffects", "emotion");
    private static final Set<String> OBSERVATION_KEYS = Set.of(
            "startSec", "endSec", "description", "role", "intensity");
    private static final Set<String> OVERALL_STYLE_KEYS = Set.of(
            "summary", "visualTone", "editingRhythm", "captionStrategy", "soundStrategy", "emotionalArc");

    public void validate(Map<String, Object> result) {
        if (result == null) {
            invalid("result가 필요합니다.");
        }
        keys(result, RESULT_KEYS, "reference_analysis.v1 result");
        exactString(result.get("schemaVersion"), SCHEMA_VERSION, "schemaVersion");

        Map<String, Object> summary = object(result.get("videoSummary"), "videoSummary");
        keys(summary, SUMMARY_KEYS, "videoSummary");
        text(summary.get("content"), "videoSummary.content");
        text(summary.get("flow"), "videoSummary.flow");
        List<?> summaryLines = list(summary.get("threeLineSummary"), "videoSummary.threeLineSummary");
        if (summaryLines.size() != 3) {
            invalid("videoSummary.threeLineSummary는 정확히 3개여야 합니다.");
        }
        summaryLines.forEach(value -> text(value, "videoSummary.threeLineSummary"));

        List<?> transcripts = list(result.get("transcriptSegments"), "transcriptSegments");
        Set<String> transcriptIds = new HashSet<>();
        double previousTranscriptEnd = -1.0d;
        for (Object value : transcripts) {
            Map<String, Object> transcript = object(value, "transcriptSegment");
            keys(transcript, TRANSCRIPT_KEYS, "transcriptSegment");
            String id = uniqueText(transcript.get("id"), transcriptIds, "transcriptSegment.id");
            double start = finiteNumber(transcript.get("startSec"), "transcriptSegment.startSec");
            double end = finiteNumber(transcript.get("endSec"), "transcriptSegment.endSec");
            orderedRange(start, end, previousTranscriptEnd, "transcriptSegment");
            previousTranscriptEnd = end;
            text(transcript.get("text"), "transcriptSegment.text");
            if (id == null) {
                invalid("transcriptSegment.id가 필요합니다.");
            }
        }

        List<?> stages = list(result.get("frameworkStages"), "frameworkStages");
        if (stages.isEmpty()) {
            invalid("frameworkStages는 비어 있을 수 없습니다.");
        }
        Set<String> stageIds = new HashSet<>();
        double previousStageEnd = -1.0d;
        for (Object value : stages) {
            Map<String, Object> stage = object(value, "frameworkStage");
            keys(stage, STAGE_KEYS, "frameworkStage");
            String id = uniqueText(stage.get("id"), stageIds, "frameworkStage.id");
            double start = finiteNumber(stage.get("startSec"), "frameworkStage.startSec");
            double end = finiteNumber(stage.get("endSec"), "frameworkStage.endSec");
            orderedRange(start, end, previousStageEnd, "frameworkStage");
            previousStageEnd = end;
            text(stage.get("name"), "frameworkStage.name");
            text(stage.get("role"), "frameworkStage.role");
            text(stage.get("contentSummary"), "frameworkStage.contentSummary");
            List<?> transcriptReferences = list(stage.get("transcriptSegmentIds"), "frameworkStage.transcriptSegmentIds");
            Set<String> stageTranscriptIds = new HashSet<>();
            transcriptReferences.forEach(reference -> {
                String transcriptId = text(reference, "frameworkStage.transcriptSegmentIds");
                if (!transcriptIds.contains(transcriptId) || !stageTranscriptIds.add(transcriptId)) {
                    invalid("frameworkStage.transcriptSegmentIds가 transcriptSegments와 일치하지 않습니다.");
                }
            });
            Map<String, Object> style = object(stage.get("style"), "frameworkStage.style");
            keys(style, STYLE_KEYS, "frameworkStage.style");
            STYLE_KEYS.forEach(key -> observations(style.get(key), "frameworkStage.style." + key));
            if (id == null) {
                invalid("frameworkStage.id가 필요합니다.");
            }
        }

        Map<String, Object> overallStyle = object(result.get("overallStyle"), "overallStyle");
        keys(overallStyle, OVERALL_STYLE_KEYS, "overallStyle");
        OVERALL_STYLE_KEYS.forEach(key -> text(overallStyle.get(key), "overallStyle." + key));
        text(result.get("exportPrompt"), "exportPrompt");
    }

    private void observations(Object value, String field) {
        List<?> values = list(value, field);
        values.forEach(item -> {
            Map<String, Object> observation = object(item, field);
            keys(observation, OBSERVATION_KEYS, field);
            double start = finiteNumber(observation.get("startSec"), field + ".startSec");
            double end = finiteNumber(observation.get("endSec"), field + ".endSec");
            orderedRange(start, end, -1.0d, field);
            text(observation.get("description"), field + ".description");
            text(observation.get("role"), field + ".role");
            String intensity = text(observation.get("intensity"), field + ".intensity");
            if (!Set.of("low", "medium", "high").contains(intensity)) {
                invalid(field + ".intensity가 올바르지 않습니다.");
            }
        });
    }

    private void keys(Map<String, Object> value, Set<String> expected, String field) {
        if (!value.keySet().equals(expected)) {
            invalid(field + "의 key set이 올바르지 않습니다.");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Object value, String field) {
        if (!(value instanceof Map<?, ?> raw)) {
            invalid(field + " object가 필요합니다.");
        }
        Map<String, Object> result = (Map<String, Object>) value;
        if (result.keySet().stream().anyMatch(key -> !(key instanceof String))) {
            invalid(field + " key가 문자열이어야 합니다.");
        }
        return result;
    }

    private List<?> list(Object value, String field) {
        if (!(value instanceof List<?> list)) {
            invalid(field + " array가 필요합니다.");
        }
        return (List<?>) value;
    }

    private String uniqueText(Object value, Set<String> seen, String field) {
        String text = text(value, field);
        if (!seen.add(text)) {
            invalid(field + "는 unique해야 합니다.");
        }
        return text;
    }

    private String text(Object value, String field) {
        if (!(value instanceof String text) || !StringUtils.hasText(text)) {
            invalid(field + "는 nonblank 문자열이어야 합니다.");
        }
        return ((String) value).trim();
    }

    private void exactString(Object value, String expected, String field) {
        if (!(value instanceof String) || !expected.equals(value)) {
            invalid(field + "은 " + expected + "이어야 합니다.");
        }
    }

    private double finiteNumber(Object value, String field) {
        if (!(value instanceof Number number) || !Double.isFinite(number.doubleValue())) {
            invalid(field + "는 finite number여야 합니다.");
        }
        return ((Number) value).doubleValue();
    }

    private void orderedRange(double start, double end, double previousEnd, String field) {
        if (start < 0.0d || end <= start || (previousEnd >= 0.0d && start < previousEnd)) {
            invalid(field + " 시간 범위가 ordered/non-overlapping이어야 합니다.");
        }
    }

    private void invalid(String message) {
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, message);
    }
}
