package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BriefVersion;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

@Schema(description = "브리프 상세 응답. approve/revise 화면에서 사용하는 최종 기획안 surface")
public record BriefDetailResponse(
        @Schema(description = "Project UUID")
        UUID projectId,
        @Schema(description = "Brief version UUID")
        UUID briefVersionId,
        @Schema(description = "프로젝트 내 브리프 버전 번호", example = "1")
        int versionNo,
        @Schema(description = "브리프 상태", example = "REVIEW_READY")
        String status,
        @Schema(description = "브리프 생성 source type")
        String sourceType,
        @Schema(description = "브리프 제목")
        String title,
        @Schema(description = "최종 기획안/blueprint 본문")
        Map<String, Object> projectBrief,
        @Schema(description = "레퍼런스 adaptation/avoid rules")
        Map<String, Object> adaptationRules,
        @Schema(description = "승인 blocker, risk, quality score surface")
        Map<String, Object> riskReport,
        @Schema(description = "planning 요약")
        String planningSummary,
        @Schema(description = "승인자 UUID. 승인 전이면 null")
        UUID approvedBy,
        @Schema(description = "승인 일시. 승인 전이면 null")
        LocalDateTime approvedAt,
        @Schema(description = "Project status")
        String projectStatus,
        @Schema(description = "현재 project step")
        String currentStep,
        @Schema(description = "생성 일시")
        LocalDateTime createdAt,
        @Schema(description = "수정 일시")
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
