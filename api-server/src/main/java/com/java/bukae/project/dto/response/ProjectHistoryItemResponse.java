package com.java.bukae.project.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

public record ProjectHistoryItemResponse(
        UUID projectId,
        String title,
        String benchmarkUrl,
        UUID generationRequestId,
        String generationStatus,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
