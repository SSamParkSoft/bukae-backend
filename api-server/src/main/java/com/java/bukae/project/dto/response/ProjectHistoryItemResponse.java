package com.java.bukae.project.dto.response;

import java.time.LocalDateTime;
import java.util.List;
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
        LocalDateTime generationCompletedAt,
        String retentionPlan,
        LocalDateTime expiresAt,
        Integer remainingDays,
        String retentionStatus,
        String memo,
        List<UUID> categoryIds
) {
    @Deprecated
    public LocalDateTime analysisCompletedAt() {
        return generationCompletedAt;
    }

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
                null, null, null, null, null, null, null, List.of());
    }

    public ProjectHistoryItemResponse(
            UUID projectId, String title, String benchmarkUrl, String thumbnailUrl, String mainText,
            Double durationSeconds, UUID generationRequestId, String generationStatus,
            LocalDateTime createdAt, LocalDateTime updatedAt, String platformType,
            LocalDateTime generationCompletedAt, String retentionPlan, LocalDateTime expiresAt,
            Integer remainingDays, String retentionStatus
    ) {
        this(projectId, title, benchmarkUrl, thumbnailUrl, mainText, durationSeconds,
                generationRequestId, generationStatus, createdAt, updatedAt, platformType,
                generationCompletedAt, retentionPlan, expiresAt, remainingDays, retentionStatus,
                null, List.of());
    }
}
