package com.java.bukae.project.dto.response;

import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;

@Schema(description = "프론트 복구 UI에서 사용하는 공통 failure surface")
public record FailureSurfaceResponse(
        @Schema(description = "장애가 발생한 project stage", example = "PLANNING")
        String stage,
        @Schema(description = "장애 카테고리")
        String category,
        @Schema(description = "사용자에게 보여줄 수 있는 요약")
        String summary,
        @Schema(description = "사용자 재시도 가능 여부")
        Boolean retryable,
        @Schema(description = "추천 복구 액션")
        String suggestedAction,
        @Schema(description = "장애 source")
        String source,
        @Schema(description = "장애 발생 일시")
        LocalDateTime occurredAt,
        @Schema(description = "내부 에러 코드")
        String code,
        @Schema(description = "내부 에러 메시지")
        String message
) {
}
