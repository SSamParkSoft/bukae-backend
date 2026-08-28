package com.java.bukae.project.service;

import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Closed public contract for newly admitted reference analyses. */
@Component
public class ReferenceAnalysisV3CanonicalResultValidator {
    public static final String SCHEMA_VERSION = "reference_analysis.v3";
    private static final Set<String> ROOT = Set.of("schemaVersion", "videoSummary", "transcriptSegments", "scenes", "frameworkStages");
    private static final Set<String> SCENE = Set.of(
            "id", "startSec", "endSec", "subject", "action", "camera", "framing", "composition",
            "captionSignals", "audioSignals", "visibleContent", "narrativeFunction");
    private static final Set<String> STAGE = Set.of("id", "name", "startSec", "endSec", "role", "contentSummary", "transcriptSegmentIds", "sceneIds", "integratedInterpretation", "videoEvidence");
    private static final Set<String> EVIDENCE = Set.of("referenceAnalysisId", "frameworkStageId", "startSec", "endSec", "observation");

    public void validate(Map<String, Object> result, BigDecimal durationSec) {
        if (result == null || !ROOT.equals(result.keySet()) || !SCHEMA_VERSION.equals(result.get("schemaVersion"))) fail();
        if (durationSec == null) fail();
        try {
            durationSec = ReferenceDurationCanonicalizer.validateCanonical(durationSec);
        } catch (RuntimeException error) {
            fail();
        }
        Map<String, Map<String, Object>> scenes = validateScenes(result.get("scenes"), durationSec);
        List<?> stages = list(result.get("frameworkStages"));
        if (stages.isEmpty()) fail();
        Set<String> ids = new HashSet<>();
        Set<String> ownedSceneIds = new HashSet<>();
        BigDecimal previousEnd = BigDecimal.ZERO;
        for (Object raw : stages) {
            Map<String, Object> stage = map(raw);
            if (!STAGE.equals(stage.keySet())) fail();
            String id = text(stage.get("id"));
            if (!ids.add(id)) fail();
            BigDecimal start = number(stage.get("startSec"));
            BigDecimal end = number(stage.get("endSec"));
            if (start.signum() < 0 || end.compareTo(start) < 0 || start.compareTo(previousEnd) < 0 || end.compareTo(durationSec) > 0) fail();
            previousEnd = end;
            text(stage.get("name")); text(stage.get("role")); text(stage.get("contentSummary")); text(stage.get("integratedInterpretation"));
            list(stage.get("transcriptSegmentIds")); list(stage.get("sceneIds"));
            List<?> sceneIds = list(stage.get("sceneIds"));
            if (sceneIds.isEmpty()) fail();
            Map<String, Object> firstScene = null;
            Map<String, Object> lastScene = null;
            Set<String> stageSceneIds = new HashSet<>();
            for (Object sceneIdValue : sceneIds) {
                String sceneId = text(sceneIdValue);
                Map<String, Object> scene = scenes.get(sceneId);
                if (scene == null || !stageSceneIds.add(sceneId) || !ownedSceneIds.add(sceneId)) fail();
                if (firstScene == null) firstScene = scene;
                lastScene = scene;
            }
            if (firstScene == null || lastScene == null
                    || number(firstScene.get("startSec")).compareTo(start) != 0
                    || number(lastScene.get("endSec")).compareTo(end) != 0) fail();
            List<?> evidence = list(stage.get("videoEvidence"));
            if (evidence.isEmpty()) fail();
            for (Object evidenceRaw : evidence) {
                Map<String, Object> value = map(evidenceRaw);
                if (!EVIDENCE.equals(value.keySet()) || !id.equals(value.get("frameworkStageId")) || !StringUtils.hasText(String.valueOf(value.get("referenceAnalysisId")))) fail();
                BigDecimal evidenceStart = number(value.get("startSec"));
                BigDecimal evidenceEnd = number(value.get("endSec"));
                if (evidenceStart.compareTo(start) < 0 || evidenceEnd.compareTo(evidenceStart) < 0 || evidenceEnd.compareTo(end) > 0) fail();
                text(value.get("observation"));
            }
        }
        if (ownedSceneIds.size() != scenes.size()) fail();
    }

    private Map<String, Map<String, Object>> validateScenes(Object rawScenes, BigDecimal durationSec) {
        List<?> values = list(rawScenes);
        if (values.isEmpty()) fail();
        Map<String, Map<String, Object>> byId = new HashMap<>();
        BigDecimal previousEnd = null;
        for (Object raw : values) {
            Map<String, Object> scene = map(raw);
            if (!SCENE.equals(scene.keySet())) fail();
            String id = text(scene.get("id"));
            if (byId.containsKey(id)) fail();
            BigDecimal start = number(scene.get("startSec"));
            BigDecimal end = number(scene.get("endSec"));
            if (start.signum() < 0 || end.compareTo(start) <= 0
                    || (previousEnd == null ? start.signum() != 0 : start.compareTo(previousEnd) != 0)
                    || end.compareTo(durationSec) > 0) fail();
            for (String key : Set.of("subject", "action", "camera", "framing", "composition", "visibleContent", "narrativeFunction")) {
                text(scene.get(key));
            }
            textList(scene.get("captionSignals"));
            textList(scene.get("audioSignals"));
            byId.put(id, scene);
            previousEnd = end;
        }
        if (previousEnd == null || previousEnd.compareTo(durationSec) != 0) fail();
        return byId;
    }

    @SuppressWarnings("unchecked") private Map<String, Object> map(Object value) { if (!(value instanceof Map<?, ?> map)) fail(); return (Map<String, Object>) value; }
    private List<?> list(Object value) {
        if (value instanceof List<?> list) return list;
        fail();
        return List.of();
    }
    private void textList(Object value) { for (Object item : list(value)) text(item); }
    private String text(Object value) {
        if (value instanceof String text && StringUtils.hasText(text)) return text.trim();
        fail();
        return "";
    }
    private BigDecimal number(Object value) { try { return ReferenceDurationCanonicalizer.decimal(value); } catch (RuntimeException error) { fail(); return BigDecimal.ZERO; } }
    private void fail() { throw new IllegalArgumentException("reference_analysis.v3 result is invalid"); }
}
