package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BenchmarkSubmission;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record BenchmarkSubmissionResponse(
        UUID projectId,
        UUID benchmarkSubmissionId,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType,
        String submissionStatus,
        List<String> requestedReferencePoints,
        String projectStatus,
        String currentStep,
        LocalDateTime submittedAt
) {

    public static BenchmarkSubmissionResponse from(
            UUID projectId,
            String projectStatus,
            String currentStep,
            BenchmarkSubmission submission
    ) {
        return new BenchmarkSubmissionResponse(
                projectId,
                submission.getBenchmarkSubmissionId(),
                submission.getSourceUrl(),
                submission.getNormalizedSourceUrl(),
                submission.getPlatformType() != null ? submission.getPlatformType().name() : null,
                submission.getStatus().name(),
                submission.getRequestedReferencePoints(),
                projectStatus,
                currentStep,
                submission.getSubmittedAt()
        );
    }
}
