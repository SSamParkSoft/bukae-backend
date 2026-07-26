package com.java.bukae.project.dto.response;

import java.time.LocalDateTime;
import java.util.UUID;

public record ProjectHistoryItemResponse(
        UUID projectId,
        String title,
        String benchmarkUrl,
        String thumbnailUrl,
        String mainText,
        Double durationSeconds,
        UUID generationRequestId,
        String generationStatus,
        LocalDateTime createdAt,
        LocalDateTime updatedAt,
        String platformType,
        LocalDateTime analysisCompletedAt,
        String retentionPlan,
        LocalDateTime expiresAt,
        int remainingDays,
        String retentionStatus
) {
    public ProjectHistoryItemResponse(
            UUID projectId,
            String title,
            String benchmarkUrl,
            String thumbnailUrl,
            String mainText,
            Double durationSeconds,
            UUID generationRequestId,
            String generationStatus,
            LocalDateTime createdAt,
            LocalDateTime updatedAt
    ) {
        this(projectId, title, benchmarkUrl, thumbnailUrl, mainText, durationSeconds,
                generationRequestId, generationStatus, createdAt, updatedAt,
                null, null, null, null, 1, null);
    }
}
