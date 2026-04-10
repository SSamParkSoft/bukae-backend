package com.java.bukae.project.dto.response;

import java.time.LocalDateTime;

public record FailureSurfaceResponse(
        String stage,
        String category,
        String summary,
        Boolean retryable,
        String suggestedAction,
        String source,
        LocalDateTime occurredAt,
        String code,
        String message
) {
}
