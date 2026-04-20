package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowSubmitBenchmarkSignal(
        UUID projectId,
        UUID benchmarkSubmissionId,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType
) {
}
