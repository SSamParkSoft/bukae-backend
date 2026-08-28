package com.java.bukae.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.math.BigDecimal;

public final class ReferenceAnalysisV3Fixture {
    private ReferenceAnalysisV3Fixture() { }

    public static Map<String, Object> result() {
        return result(new BigDecimal("1.5"));
    }

    public static Map<String, Object> result(BigDecimal authoritativeDuration) {
        double duration = authoritativeDuration.doubleValue();
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("referenceAnalysisId", UUID.randomUUID().toString());
        evidence.put("frameworkStageId", "stage-1");
        evidence.put("startSec", 0.0d);
        evidence.put("endSec", duration);
        evidence.put("observation", "Opening image establishes the hook.");
        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("id", "stage-1");
        stage.put("name", "Opening");
        stage.put("startSec", 0.0d);
        stage.put("endSec", duration);
        stage.put("role", "hook");
        stage.put("contentSummary", "The creator introduces the subject.");
        stage.put("transcriptSegmentIds", List.of("transcript-1"));
        stage.put("sceneIds", List.of("scene-1"));
        stage.put("integratedInterpretation", "The concise opening establishes curiosity and clarifies the narrative direction.");
        stage.put("videoEvidence", List.of(evidence));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "reference_analysis.v3");
        result.put("videoSummary", Map.of(
                "content", "A concise reference analysis.",
                "flow", "Opening to resolution.",
                "threeLineSummary", List.of("Opening", "Development", "Resolution")));
        result.put("transcriptSegments", List.of(Map.of(
                "id", "transcript-1", "startSec", 0.0d, "endSec", duration, "text", "Reference transcript.")));
        result.put("scenes", List.of(Map.ofEntries(
                Map.entry("id", "scene-1"), Map.entry("startSec", 0.0d), Map.entry("endSec", duration),
                Map.entry("subject", "creator"), Map.entry("action", "introduces the subject"), Map.entry("camera", "close-up"),
                Map.entry("framing", "single subject"), Map.entry("composition", "centered"), Map.entry("captionSignals", List.of()),
                Map.entry("audioSignals", List.of()), Map.entry("visibleContent", "the subject is visible"), Map.entry("narrativeFunction", "hook"))));
        result.put("frameworkStages", List.of(stage));
        return result;
    }
}
