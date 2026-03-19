package com.java.bukae.project.dto.internal.response;

import java.util.List;
import java.util.UUID;

public record BenchmarkExecutionContextResponse(
        UUID projectId,
        UUID benchmarkSubmissionId,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType,
        List<String> requestedReferencePoints
) {
}
