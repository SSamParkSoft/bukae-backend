package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

@Schema(description = "생성 실행 요청")
public record CreateGenerationRequest(
        @Schema(description = "생성 기준 브리프 버전 ID. 생략 시 active brief 사용")
        UUID briefVersionId,

        @Size(max = 50, message = "generation_mode는 50자를 초과할 수 없습니다.")
        @Schema(description = "생성 모드", example = "single")
        String generationMode,

        @Positive(message = "variant_count는 1 이상이어야 합니다.")
        @Schema(description = "생성 variant 수", example = "1")
        Integer variantCount
) {
}
