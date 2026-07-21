package com.java.bukae.project.dto.response;

import java.util.List;
import java.util.UUID;

public record BenchmarkSceneTranscriptsResponse(
        UUID projectId,
        UUID benchmarkSubmissionId,
        UUID benchmarkAnalysisId,
        String submissionStatus,
        String analysisStatus,
        String analysisVersion,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType,
        String language,
        boolean available,
        String unavailableReason,
        int sceneCount,
        Double totalDurationSec,
        String transcriptMode,
        String scriptTracksVersion,
        List<BenchmarkFixedOverlayResponse> fixedOverlays,
        List<BenchmarkScriptTrackSegmentResponse> narrationSegments,
        List<BenchmarkScriptTrackSegmentResponse> screenTextEvents,
        List<BenchmarkSceneTranscriptItemResponse> scenes
) {
}
