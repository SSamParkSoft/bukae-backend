package com.java.bukae.user.dto;

import com.java.bukae.user.entity.UserMallConfig;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

import java.time.LocalDateTime;

/**
 * <h2>쇼핑몰 트래킹 ID 설정 응답 DTO</h2>
 */
@Builder
@Schema(description = "쇼핑몰 트래킹 ID 설정 응답")
public record MallConfigResponse(
        @Schema(description = "쇼핑몰 타입")
        String mallType,

        @Schema(description = "설정된 트래킹 ID")
        String trackingId,

        @Schema(description = "마지막 수정 일시")
        LocalDateTime updatedAt
) {
    /**
     * Entity -> DTO 변환 정적 팩토리 메서드
     */
    public static MallConfigResponse from(UserMallConfig entity) {
        return MallConfigResponse.builder()
                .mallType(entity.getMallType().name())
                .trackingId(entity.getTrackingId())
                .updatedAt(entity.getUpdatedAt())
                .build();
    }
}