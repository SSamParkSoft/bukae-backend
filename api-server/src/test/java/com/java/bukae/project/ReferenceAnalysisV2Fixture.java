package com.java.bukae.project;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Stable canonical reference_analysis.v2 fixture shared by Backend tests. */
public final class ReferenceAnalysisV2Fixture {

    private ReferenceAnalysisV2Fixture() {
    }

    public static Map<String, Object> result() {
        Map<String, Object> videoSummary = new LinkedHashMap<>();
        videoSummary.put("content", "A concise visual reference.");
        videoSummary.put("flow", "Hook then payoff.");
        videoSummary.put("threeLineSummary", List.of("one", "two", "three"));

        Map<String, Object> transcript = new LinkedHashMap<>();
        transcript.put("id", "transcript-1");
        transcript.put("startSec", 0.0d);
        transcript.put("endSec", 1.5d);
        transcript.put("text", "first line");

        Map<String, Object> scene = new LinkedHashMap<>();
        scene.put("id", "scene-1");
        scene.put("startSec", 0.0d);
        scene.put("endSec", 1.5d);
        scene.put("subject", "a creator");
        scene.put("action", "opens the reference");
        scene.put("camera", "static close shot");
        scene.put("framing", "centered");
        scene.put("composition", "single subject");
        scene.put("captionSignals", List.of("none"));
        scene.put("audioSignals", List.of("light room tone"));
        scene.put("visibleContent", "Opening visual");
        scene.put("narrativeFunction", "hook");

        Map<String, Object> style = new LinkedHashMap<>();
        style.put("camera", List.of());
        style.put("composition", List.of());
        style.put("editing", List.of());
        style.put("caption", List.of());
        style.put("bgm", List.of());
        style.put("soundEffects", List.of());
        style.put("emotion", List.of());

        Map<String, Object> stage = new LinkedHashMap<>();
        stage.put("id", "stage-1");
        stage.put("name", "Opening");
        stage.put("startSec", 0.0d);
        stage.put("endSec", 1.5d);
        stage.put("role", "hook");
        stage.put("contentSummary", "Opening visual");
        stage.put("transcriptSegmentIds", List.of("transcript-1"));
        stage.put("sceneIds", List.of("scene-1"));
        stage.put("style", style);

        Map<String, Object> overallStyle = new LinkedHashMap<>();
        overallStyle.put("summary", "Clean");
        overallStyle.put("visualTone", "Bright");
        overallStyle.put("editingRhythm", "Fast");
        overallStyle.put("captionStrategy", "Subtitle");
        overallStyle.put("soundStrategy", "Light");
        overallStyle.put("emotionalArc", "Curious");

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("schemaVersion", "reference_analysis.v2");
        result.put("videoSummary", videoSummary);
        result.put("transcriptSegments", List.of(transcript));
        result.put("scenes", List.of(scene));
        result.put("frameworkStages", List.of(stage));
        result.put("overallStyle", overallStyle);
        result.put("exportPrompt", "Preserve the reference flow.");
        return result;
    }
}
