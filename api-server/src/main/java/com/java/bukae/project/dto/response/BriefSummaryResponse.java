package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BriefVersion;

import java.time.LocalDateTime;
import java.util.UUID;

public record BriefSummaryResponse(
        UUID briefVersionId,
        int versionNo,
        String status,
        String sourceType,
        String title,
        String planningSummary,
        LocalDateTime approvedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static BriefSummaryResponse from(BriefVersion briefVersion) {
        return new BriefSummaryResponse(
                briefVersion.getBriefVersionId(),
                briefVersion.getVersionNo(),
                briefVersion.getStatus().name(),
                briefVersion.getSourceType(),
                briefVersion.getTitle(),
                briefVersion.getPlanningSummary(),
                briefVersion.getApprovedAt(),
                briefVersion.getCreatedAt(),
                briefVersion.getUpdatedAt()
        );
    }
}
