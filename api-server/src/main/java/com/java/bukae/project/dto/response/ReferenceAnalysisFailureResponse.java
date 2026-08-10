package com.java.bukae.project.dto.response;

/**
 * Stable owner-facing failure surface for reference analysis.
 * Provider/internal detail is deliberately reduced to the frozen code set.
 */
public record ReferenceAnalysisFailureResponse(
        String code,
        String message,
        boolean retryable
) {
}
