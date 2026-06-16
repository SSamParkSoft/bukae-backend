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
            map.forEach((key, item) -> result.put(String.valueOf(key), publicNormalizedTab(String.valueOf(key), item)));
            return result;
        }
        return null;
    }

    private static Map<String, Object> publicAnalysisRawPayload(Map<String, Object> analysisRawPayload) {
        if (analysisRawPayload == null || analysisRawPayload.isEmpty()) {
            return Map.of();
        }
        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        copyIfPresent(analysisRawPayload, result, "platform_type");
        copyIfPresent(analysisRawPayload, result, "scene_pacing_metrics");
        return result;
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

    private static Object publicNormalizedTab(String tabKey, Object value) {
        if ("source".equals(tabKey)) {
            return publicSourceTab(value);
        }
        if ("thumbnail".equals(tabKey) || "thumbnail_analysis".equals(tabKey)) {
            return publicThumbnailTab(value);
        }
        return value;
    }

    private static Object publicSourceTab(Object value) {
        if (!(value instanceof Map<?, ?> source)) {
            return value;
        }

        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) -> {
            String stringKey = String.valueOf(key);
            if ("video".equals(stringKey)) {
                result.put(stringKey, publicSourceVideo(item));
                return;
            }
            if ("metadata".equals(stringKey)) {
                result.put(stringKey, withoutKeys(item, "thumbnail_storage_key"));
                return;
            }
            result.put(stringKey, item);
        });
        return result;
    }

    private static Object publicSourceVideo(Object value) {
        return withoutKeys(
                value,
                "storageKey",
                "storage_key",
                "mutedOcrPublicUrl",
                "muted_ocr_public_url",
                "mutedOcrStorageKey",
                "muted_ocr_storage_key"
        );
    }

    private static Object publicThumbnailTab(Object value) {
        return withoutKeys(value, "storageKey", "storage_key");
    }

    private static Object withoutKeys(Object value, String... blockedKeys) {
        if (!(value instanceof Map<?, ?> source)) {
            return value;
        }

        LinkedHashMap<String, Object> result = new LinkedHashMap<>();
        source.forEach((key, item) -> {
            String stringKey = String.valueOf(key);
            for (String blockedKey : blockedKeys) {
                if (blockedKey.equals(stringKey)) {
                    return;
                }
            }
            result.put(stringKey, item);
        });
        return result;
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
