package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record CombinedHistoryItemResponse(
        ItemType itemType,
        UUID itemId,
        String status,
        LocalDateTime occurredAt,
        ProjectHistoryItemResponse project,
        ReferenceHistory reference
) {

    public enum ItemType {
        PROJECT,
        REFERENCE
    }

    public record ReferenceHistory(
            UUID referenceAnalysisId,
            UUID sourceId,
            String title,
            String platform,
            String platformVideoId,
            ReferenceAnalysisStatus status,
            ReferenceFailure failure,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            List<UUID> categoryIds
    ) {
    }
}
