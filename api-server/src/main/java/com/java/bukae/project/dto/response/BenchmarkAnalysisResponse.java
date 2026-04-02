package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BenchmarkAnalysis;
import com.java.bukae.project.entity.BenchmarkSubmission;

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
        boolean readyForReferenceSelection,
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
        Map<String, Object> analysisRawPayload,
        List<String> requestedReferencePoints,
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
                "PENDING",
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
                submission.getRequestedReferencePoints(),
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
                analysis.getAnalysisRawPayload(),
                submission != null ? submission.getRequestedReferencePoints() : null,
                projectStatus,
                currentStep,
                analysis.getCompletedAt()
        );
    }
}
