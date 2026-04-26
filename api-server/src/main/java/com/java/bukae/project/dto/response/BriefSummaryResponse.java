package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.BriefVersion;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.UUID;

@Schema(description = "브리프 버전 목록 응답")
public record BriefSummaryResponse(
        @Schema(description = "Brief version UUID")
        UUID briefVersionId,
        @Schema(description = "프로젝트 내 브리프 버전 번호", example = "1")
        int versionNo,
        @Schema(description = "브리프 상태", example = "REVIEW_READY")
        String status,
        @Schema(description = "브리프 생성 source type", example = "planning_state_payload_bridge")
        String sourceType,
        @Schema(description = "브리프 제목")
        String title,
        @Schema(description = "브리프 요약")
        String planningSummary,
        @Schema(description = "승인 일시. 승인 전이면 null")
        LocalDateTime approvedAt,
        @Schema(description = "생성 일시")
        LocalDateTime createdAt,
        @Schema(description = "수정 일시")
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
