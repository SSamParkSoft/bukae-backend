package com.java.bukae.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class ReferenceAnalysisV3Fixture {
    private ReferenceAnalysisV3Fixture() { }

    public static Map<String, Object> result() {
        Map<String, Object> evidence = new LinkedHashMap<>();
        evidence.put("referenceAnalysisId", UUID.randomUUID().toString());
        evidence.put("frameworkStageId", "stage-1");
        evidence.put("startSec", 0.0d);
        evidence.put("endSec", 1.0d);
        evidence.put("observation", "Opening image establishes the hook.");
        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("id", "stage-1");
        stage.put("name", "Opening");
        stage.put("startSec", 0.0d);
        stage.put("endSec", 1.0d);
        stage.put("role", "hook");
        stage.put("contentSummary", "The creator introduces the subject.");
        stage.put("transcriptSegmentIds", List.of());
        stage.put("sceneIds", List.of());
        stage.put("integratedInterpretation", "The concise opening establishes curiosity and clarifies the narrative direction.");
        stage.put("videoEvidence", List.of(evidence));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "reference_analysis.v3");
        result.put("videoSummary", Map.of());
        result.put("transcriptSegments", List.of());
        result.put("scenes", List.of());
        result.put("frameworkStages", List.of(stage));
        return result;
    }
}
