package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BriefVersion;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record BriefDetailResponse(
        UUID projectId,
        UUID briefVersionId,
        int versionNo,
        String status,
        String sourceType,
        String title,
        Map<String, Object> projectBrief,
        Map<String, Object> adaptationRules,
        Map<String, Object> riskReport,
        String planningSummary,
        UUID approvedBy,
        LocalDateTime approvedAt,
        String projectStatus,
        String currentStep,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static BriefDetailResponse from(BriefVersion briefVersion, String projectStatus, String currentStep) {
        return new BriefDetailResponse(
                briefVersion.getProjectId(),
                briefVersion.getBriefVersionId(),
                briefVersion.getVersionNo(),
                briefVersion.getStatus().name(),
                briefVersion.getSourceType(),
                briefVersion.getTitle(),
                briefVersion.getProjectBrief(),
                briefVersion.getAdaptationRules(),
                briefVersion.getRiskReport(),
                briefVersion.getPlanningSummary(),
                briefVersion.getApprovedBy(),
                briefVersion.getApprovedAt(),
                projectStatus,
                currentStep,
                briefVersion.getCreatedAt(),
                briefVersion.getUpdatedAt()
        );
    }
}
