package com.java.bukae.project.dto.internal.request;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record BenchmarkAnalysisCompleteRequest(
        UUID benchmarkSubmissionId,
        String analysisVersion,
        String videoTypeGuess,
        String hookSummary,
        String editPace,
        String subtitleStyleSummary,
        String narrationStyleSummary,
        String persuasionStructureSummary,
        String targetAudienceGuess,
        List<String> adaptableElements,
        List<String> doNotCopyElements,
        Map<String, Object> benchmarkProfile,
        Map<String, Object> benchmarkDna,
        Map<String, Object> riskReport,
        Map<String, Object> analysisRawPayload
) {
}
