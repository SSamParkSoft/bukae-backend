package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Closed-shape validator for the V2-only individual reference result.
 *
 * <p>The validator deliberately keeps scenes and their stage ownership in the
 * JSON document. It never invents IDs, repairs ranges, or creates renderer
 * fallback data.</p>
 */
@Component
public class ReferenceAnalysisV2CanonicalResultValidator {

    public static final String SCHEMA_VERSION = "reference_analysis.v2";

    private static final Set<String> RESULT_KEYS = Set.of(
            "schemaVersion", "videoSummary", "transcriptSegments", "scenes",
            "frameworkStages", "overallStyle", "exportPrompt");
    private static final Set<String> SUMMARY_KEYS = Set.of("content", "flow", "threeLineSummary");
    private static final Set<String> TRANSCRIPT_KEYS = Set.of("id", "startSec", "endSec", "text");
    private static final Set<String> SCENE_KEYS = Set.of(
            "id", "startSec", "endSec", "subject", "action", "camera", "framing",
            "composition", "captionSignals", "audioSignals", "visibleContent", "narrativeFunction");
    private static final Set<String> STAGE_KEYS = Set.of(
            "id", "name", "startSec", "endSec", "role", "contentSummary",
            "transcriptSegmentIds", "sceneIds", "style");
    private static final Set<String> STYLE_KEYS = Set.of(
            "camera", "composition", "editing", "caption", "bgm", "soundEffects", "emotion");
    private static final Set<String> OBSERVATION_KEYS = Set.of(
            "startSec", "endSec", "sceneIds", "choice", "pattern", "effect", "role", "intensity");
    private static final Set<String> OVERALL_STYLE_KEYS = Set.of(
            "summary", "visualTone", "editingRhythm", "captionStrategy", "soundStrategy", "emotionalArc");
    private static final Set<String> INTENSITIES = Set.of("low", "medium", "high");

    public void validate(Map<String, Object> result) {
        validate(result, null);
    }

    public void validate(Map<String, Object> result, BigDecimal authoritativeDurationSec) {
        if (result == null) {
            invalid("result가 필요합니다.");
        }
        if (authoritativeDurationSec != null) {
            try {
                ReferenceDurationCanonicalizer.validateCanonical(authoritativeDurationSec);
            } catch (ReferenceDurationContractException exception) {
                throw exception;
            }
        }
        exactKeys(result, RESULT_KEYS, "reference_analysis.v2 result");
        exactString(result.get("schemaVersion"), SCHEMA_VERSION, "schemaVersion");
        validateSummary(object(result.get("videoSummary"), "videoSummary"));

        List<?> transcriptValues = list(result.get("transcriptSegments"), "transcriptSegments");
        Set<String> transcriptIds = new HashSet<>();
        BigDecimal previousTranscriptEnd = null;
        for (Object value : transcriptValues) {
            Map<String, Object> transcript = object(value, "transcriptSegment");
            exactKeys(transcript, TRANSCRIPT_KEYS, "transcriptSegment");
            String id = uniqueText(transcript.get("id"), transcriptIds, "transcriptSegment.id");
            BigDecimal start = timestamp(transcript.get("startSec"), "transcriptSegment.startSec");
            BigDecimal end = timestamp(transcript.get("endSec"), "transcriptSegment.endSec");
            orderedRange(start, end, previousTranscriptEnd, authoritativeDurationSec, "transcriptSegment");
            previousTranscriptEnd = end;
            text(transcript.get("text"), "transcriptSegment.text");
            if (id == null) {
                invalid("transcriptSegment.id가 필요합니다.");
            }
        }

        List<?> sceneValues = list(result.get("scenes"), "scenes");
        if (sceneValues.isEmpty()) {
            invalid("scenes는 비어 있을 수 없습니다.");
        }
        Map<String, Map<String, Object>> scenesById = new HashMap<>();
        Set<String> sceneIds = new HashSet<>();
        BigDecimal previousSceneEnd = null;
        for (Object value : sceneValues) {
            Map<String, Object> scene = object(value, "scene");
            exactKeys(scene, SCENE_KEYS, "scene");
            String id = uniqueText(scene.get("id"), sceneIds, "scene.id");
            BigDecimal start = timestamp(scene.get("startSec"), "scene.startSec");
            BigDecimal end = timestamp(scene.get("endSec"), "scene.endSec");
            orderedRange(start, end, previousSceneEnd, authoritativeDurationSec, "scene");
            previousSceneEnd = end;
            for (String field : Set.of(
                    "subject", "action", "camera", "framing", "composition",
                    "visibleContent", "narrativeFunction")) {
                text(scene.get(field), "scene." + field);
            }
            textList(scene.get("captionSignals"), "scene.captionSignals");
            textList(scene.get("audioSignals"), "scene.audioSignals");
            scenesById.put(id, scene);
        }

        List<?> stageValues = list(result.get("frameworkStages"), "frameworkStages");
        if (stageValues.isEmpty()) {
            invalid("frameworkStages는 비어 있을 수 없습니다.");
        }
        Set<String> stageIds = new HashSet<>();
        Set<String> ownedSceneIds = new HashSet<>();
        BigDecimal previousStageEnd = null;
        for (Object value : stageValues) {
            Map<String, Object> stage = object(value, "frameworkStage");
            exactKeys(stage, STAGE_KEYS, "frameworkStage");
            String stageId = uniqueText(stage.get("id"), stageIds, "frameworkStage.id");
            BigDecimal stageStart = timestamp(stage.get("startSec"), "frameworkStage.startSec");
            BigDecimal stageEnd = timestamp(stage.get("endSec"), "frameworkStage.endSec");
            orderedRange(stageStart, stageEnd, previousStageEnd, authoritativeDurationSec, "frameworkStage");
            previousStageEnd = stageEnd;
            text(stage.get("name"), "frameworkStage.name");
            text(stage.get("role"), "frameworkStage.role");
            text(stage.get("contentSummary"), "frameworkStage.contentSummary");

            List<?> transcriptReferences = list(
                    stage.get("transcriptSegmentIds"), "frameworkStage.transcriptSegmentIds");
            Set<String> stageTranscriptIds = new HashSet<>();
            for (Object reference : transcriptReferences) {
                String transcriptId = text(reference, "frameworkStage.transcriptSegmentIds");
                if (!transcriptIds.contains(transcriptId) || !stageTranscriptIds.add(transcriptId)) {
                    invalid("frameworkStage.transcriptSegmentIds가 transcriptSegments와 일치하지 않습니다.");
                }
            }

            List<?> sceneReferences = list(stage.get("sceneIds"), "frameworkStage.sceneIds");
            if (sceneReferences.isEmpty()) {
                invalid("frameworkStage.sceneIds는 비어 있을 수 없습니다.");
            }
            Set<String> stageSceneIds = new HashSet<>();
            Map<String, Object> firstScene = null;
            Map<String, Object> lastScene = null;
            for (Object reference : sceneReferences) {
                String sceneId = text(reference, "frameworkStage.sceneIds");
                if (!scenesById.containsKey(sceneId) || !stageSceneIds.add(sceneId)
                        || !ownedSceneIds.add(sceneId)) {
                    invalid("frameworkStage.sceneIds가 scenes와 정확히 one-to-one이어야 합니다.");
                }
                if (firstScene == null) {
                    firstScene = scenesById.get(sceneId);
                }
                lastScene = scenesById.get(sceneId);
            }
            if (firstScene == null || lastScene == null
                    || decimal(firstScene.get("startSec"), "scene.startSec").compareTo(stageStart) != 0
                    || decimal(lastScene.get("endSec"), "scene.endSec").compareTo(stageEnd) != 0) {
                invalid("frameworkStage 범위가 linked scene 경계와 일치하지 않습니다.");
            }

            Map<String, Object> style = object(stage.get("style"), "frameworkStage.style");
            exactKeys(style, STYLE_KEYS, "frameworkStage.style");
            STYLE_KEYS.forEach(key -> observations(
                    style.get(key), "frameworkStage.style." + key, scenesById, authoritativeDurationSec));
            if (stageId == null) {
                invalid("frameworkStage.id가 필요합니다.");
            }
        }
        if (ownedSceneIds.size() != scenesById.size()) {
            invalid("모든 scene은 정확히 하나의 frameworkStage가 소유해야 합니다.");
        }

        Map<String, Object> overallStyle = object(result.get("overallStyle"), "overallStyle");
        exactKeys(overallStyle, OVERALL_STYLE_KEYS, "overallStyle");
        OVERALL_STYLE_KEYS.forEach(key -> text(overallStyle.get(key), "overallStyle." + key));
        text(result.get("exportPrompt"), "exportPrompt");
    }

    private void validateSummary(Map<String, Object> summary) {
        exactKeys(summary, SUMMARY_KEYS, "videoSummary");
        text(summary.get("content"), "videoSummary.content");
        text(summary.get("flow"), "videoSummary.flow");
        List<?> lines = list(summary.get("threeLineSummary"), "videoSummary.threeLineSummary");
        if (lines.size() != 3) {
            invalid("videoSummary.threeLineSummary는 정확히 3개여야 합니다.");
        }
        lines.forEach(value -> text(value, "videoSummary.threeLineSummary"));
    }

    private void observations(
            Object value,
            String field,
            Map<String, Map<String, Object>> scenesById,
            BigDecimal authoritativeDurationSec
    ) {
        for (Object item : list(value, field)) {
            Map<String, Object> observation = object(item, field);
            exactKeys(observation, OBSERVATION_KEYS, field);
            BigDecimal start = timestamp(observation.get("startSec"), field + ".startSec");
            BigDecimal end = timestamp(observation.get("endSec"), field + ".endSec");
            orderedRange(start, end, null, authoritativeDurationSec, field);
            List<?> sceneReferences = list(observation.get("sceneIds"), field + ".sceneIds");
            if (sceneReferences.isEmpty()) {
                invalid(field + ".sceneIds는 비어 있을 수 없습니다.");
            }
            Set<String> observationSceneIds = new HashSet<>();
            for (Object reference : sceneReferences) {
                String sceneId = text(reference, field + ".sceneIds");
                if (!scenesById.containsKey(sceneId) || !observationSceneIds.add(sceneId)) {
                    invalid(field + ".sceneIds가 canonical scenes와 일치하지 않습니다.");
                }
            }
            text(observation.get("choice"), field + ".choice");
            text(observation.get("pattern"), field + ".pattern");
            text(observation.get("effect"), field + ".effect");
            text(observation.get("role"), field + ".role");
            String intensity = text(observation.get("intensity"), field + ".intensity");
            if (!INTENSITIES.contains(intensity)) {
                invalid(field + ".intensity가 올바르지 않습니다.");
            }
        }
    }

    private void exactKeys(Map<String, Object> value, Set<String> expected, String field) {
        if (value.keySet().stream().anyMatch(key -> !(key instanceof String))
                || !value.keySet().equals(expected)) {
            invalid(field + "의 key set이 올바르지 않습니다.");
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Object value, String field) {
        if (!(value instanceof Map<?, ?> raw)) {
            invalid(field + " object가 필요합니다.");
        }
        return (Map<String, Object>) value;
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

    private void textList(Object value, String field) {
        for (Object item : list(value, field)) {
            text(item, field);
        }
    }

    private void exactString(Object value, String expected, String field) {
        if (!(value instanceof String) || !expected.equals(value)) {
            invalid(field + "은 " + expected + "이어야 합니다.");
        }
    }

    private BigDecimal timestamp(Object value, String field) {
        BigDecimal decimal = decimal(value, field);
        if (decimal.scale() > ReferenceDurationCanonicalizer.SCALE) {
            invalid(field + "은 소수점 3자리 이하여야 합니다.");
        }
        return decimal;
    }

    private BigDecimal decimal(Object value, String field) {
        try {
            return ReferenceDurationCanonicalizer.decimal(value);
        } catch (ReferenceDurationContractException exception) {
            invalid(field + "는 finite number여야 합니다.");
            return null;
        }
    }

    private void orderedRange(
            BigDecimal start,
            BigDecimal end,
            BigDecimal previousEnd,
            BigDecimal authoritativeDurationSec,
            String field
    ) {
        if (start.signum() < 0 || end.compareTo(start) <= 0
                || (previousEnd != null && start.compareTo(previousEnd) < 0)) {
            invalid(field + " 시간 범위가 ordered/non-overlapping이어야 합니다.");
        }
        if (authoritativeDurationSec != null && end.compareTo(authoritativeDurationSec) > 0) {
            throw new ReferenceDurationContractException(ReferenceDurationContractException.PUBLIC_CODE);
        }
    }

    private void invalid(String message) {
        throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, message);
    }
}
