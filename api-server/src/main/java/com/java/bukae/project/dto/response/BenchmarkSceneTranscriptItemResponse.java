package com.java.bukae.project.dto.response;

import java.util.List;
import java.util.Map;

public record BenchmarkSceneTranscriptItemResponse(
        int sceneNumber,
        String sceneRole,
        String timeRange,
        Double startTimeSec,
        Double endTimeSec,
        Double durationSec,
        String visualSummary,
        String spokenTranscript,
        Boolean spokenTranscriptInference,
        String spokenTranscriptInferenceReason,
        Boolean spokenTranscriptInaccurate,
        String spokenTranscriptInaccurateReason,
        String speechRecognitionTranscript,
        List<Map<String, Object>> speechRecognitionEvidence,
        List<String> onScreenText,
        List<String> overlayText,
        String displayScript,
        String displayScriptSource,
        String scriptSource,
        String transcriptAvailability,
        String confidence,
        String notes
) {
}
