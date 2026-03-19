package com.java.bukae.project.workflow.dto;

import java.util.List;
import java.util.UUID;

public record ProjectWorkflowSubmitBenchmarkSignal(
        UUID projectId,
        UUID benchmarkSubmissionId,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType,
        List<String> requestedReferencePoints
) {
    public ProjectWorkflowSubmitBenchmarkSignal {
        requestedReferencePoints = requestedReferencePoints == null
                ? List.of()
                : List.copyOf(requestedReferencePoints);
    }
}
