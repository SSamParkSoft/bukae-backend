package com.java.bukae.project.dto.response;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkSubmission;

import java.util.LinkedHashMap;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record BenchmarkAnalysisResponse(
        UUID projectId,
        UUID benchmarkSubmissionId,
        UUID benchmarkAnalysisId,
        String submissionStatus,
        String analysisStatus,
        boolean readyForIntake,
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
        @JsonProperty("normalized_analysis_tabs")
        Map<String, Object> normalizedAnalysisTabs,
        Map<String, Object> analysisRawPayload,
        Map<String, Object> analysisProgress,
        String projectStatus,
        String currentStep,
        LocalDateTime completedAt
) {

    public static BenchmarkAnalysisResponse pending(
            UUID projectId,
            BenchmarkSubmission submission,
            String projectStatus,
            String currentStep
    ) {
        return new BenchmarkAnalysisResponse(
                projectId,
                submission.getBenchmarkSubmissionId(),
                null,
                submission.getStatus().name(),
                analysisStatusFromSubmission(submission),
                false,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                progressFromSubmission(submission),
                projectStatus,
                currentStep,
                null
        );
    }

    public static BenchmarkAnalysisResponse from(
            UUID projectId,
            BenchmarkSubmission submission,
            BenchmarkAnalysis analysis,
            String projectStatus,
            String currentStep
    ) {
        return from(projectId, submission, analysis, projectStatus, currentStep, analysis.getAnalysisRawPayload());
    }

    public static BenchmarkAnalysisResponse from(
            UUID projectId,
            BenchmarkSubmission submission,
            BenchmarkAnalysis analysis,
            String projectStatus,
            String currentStep,
            Map<String, Object> analysisRawPayload
    ) {
        return new BenchmarkAnalysisResponse(
                projectId,
                submission != null ? submission.getBenchmarkSubmissionId() : analysis.getBenchmarkSubmissionId(),
                analysis.getBenchmarkAnalysisId(),
                submission != null ? submission.getStatus().name() : null,
                analysis.getStatus().name(),
                analysis.getStatus().name().equals("COMPLETED"),
                analysis.getAnalysisVersion(),
                analysis.getVideoTypeGuess() != null ? analysis.getVideoTypeGuess().name() : null,
                analysis.getHookSummary(),
                analysis.getEditPace(),
                analysis.getSubtitleStyleSummary(),
                analysis.getNarrationStyleSummary(),
                analysis.getPersuasionStructureSummary(),
                analysis.getTargetAudienceGuess(),
                analysis.getAdaptableElements(),
                analysis.getDoNotCopyElements(),
                analysis.getBenchmarkProfile(),
                analysis.getBenchmarkDna(),
                analysis.getRiskReport(),
                normalizedAnalysisTabs(analysisRawPayload),
                publicAnalysisRawPayload(analysisRawPayload),
                progressFromSubmission(submission, analysis),
                projectStatus,
                currentStep,
                analysis.getCompletedAt()
        );
    }

    private static Map<String, Object> normalizedAnalysisTabs(Map<String, Object> analysisRawPayload) {
        Object value = analysisRawPayload != null ? analysisRawPayload.get("normalized_analysis_tabs") : null;
        if (value instanceof Map<?, ?> map) {
            LinkedHashMap<String, Object> result = new LinkedHashMap<>();
            map.forEach((key, item) -> result.put(String.valueOf(key), item));
            return result;
        }
        return null;
    }

    private static Map<String, Object> publicAnalysisRawPayload(Map<String, Object> analysisRawPayload) {
        if (analysisRawPayload == null || analysisRawPayload.isEmpty()) {
            return Map.of();
        }
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        copyIfPresent(analysisRawPayload, result, "source_url");
        copyIfPresent(analysisRawPayload, result, "normalized_source_url");
        copySourceAssetIfPresent(analysisRawPayload, result);
        copyIfPresent(analysisRawPayload, result, "platform_type");
        copyIfPresent(analysisRawPayload, result, "scene_pacing_metrics");
        return result;
    }

    private static void copySourceAssetIfPresent(
            Map<String, Object> source,
            LinkedHashMap<String, Object> target
    ) {
        Object raw = source.get("source_asset");
        if (!(raw instanceof Map<?, ?> rawMap)) {
            return;
        }

        LinkedHashMap<String, Object> sourceAsset = new LinkedHashMap<>();
        copyMapEntryIfPresent(rawMap, sourceAsset, "status");
        copyMapEntryIfPresent(rawMap, sourceAsset, "public_url");
        if (!sourceAsset.isEmpty()) {
            target.put("source_asset", sourceAsset);
        }
    }

    private static void copyMapEntryIfPresent(
            Map<?, ?> source,
            LinkedHashMap<String, Object> target,
            String key
    ) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private static void copyIfPresent(
            Map<String, Object> source,
            LinkedHashMap<String, Object> target,
            String key
    ) {
        if (source.containsKey(key)) {
            target.put(key, source.get(key));
        }
    }

    private static String analysisStatusFromSubmission(BenchmarkSubmission submission) {
        return switch (submission.getStatus()) {
            case COMPLETED -> "COMPLETED";
            case FAILED -> "FAILED";
            case ANALYZING -> "PROCESSING";
            default -> "PENDING";
        };
    }

    private static Map<String, Object> progressFromSubmission(BenchmarkSubmission submission) {
        if (submission == null) {
            return Map.of();
        }
        Map<String, Object> progress = submission.getProgressDetail() != null
                ? submission.getProgressDetail()
                : Map.of();
        if (!"FAILED".equals(submission.getStatus().name())) {
            return progress;
        }
        return withFailure(progress, submission.getFailureCategory(), submission.getFailureSummary());
    }

    private static Map<String, Object> progressFromSubmission(
            BenchmarkSubmission submission,
            BenchmarkAnalysis analysis
    ) {
        if (analysis != null && "COMPLETED".equals(analysis.getStatus().name())) {
            return Map.of();
        }
        return progressFromSubmission(submission);
    }

    private static Map<String, Object> withFailure(
            Map<String, Object> progress,
            String failureCategory,
            String failureSummary
    ) {
        java.util.LinkedHashMap<String, Object> enriched = new java.util.LinkedHashMap<>(progress);
        enriched.put("stage", enriched.getOrDefault("stage", "failed"));
        enriched.put("failureCategory", failureCategory != null ? failureCategory : "benchmark_analysis_failed");
        enriched.put("userMessage", failureSummary != null ? failureSummary : "분석 생성에 실패했습니다. 다시 시도해 주세요.");
        return enriched;
    }
}
