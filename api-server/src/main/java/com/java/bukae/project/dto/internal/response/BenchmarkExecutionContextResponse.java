package com.java.bukae.project.dto.internal.response;

import java.util.UUID;

public record BenchmarkExecutionContextResponse(
        UUID projectId,
        UUID userId,
        UUID benchmarkSubmissionId,
        String sourceUrl,
        String normalizedSourceUrl,
        String platformType
) {
}
