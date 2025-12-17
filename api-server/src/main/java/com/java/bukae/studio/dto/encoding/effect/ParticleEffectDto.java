package com.java.bukae.studio.dto.encoding.effect;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = "파티클(입자) 효과 상세 설정")
public record ParticleEffectDto(

        @Schema(description = "효과 적용 여부", example = "true")
        boolean enabled,

        @Schema(
                description = "파티클 종류",
                example = "sparkle",
                allowableValues = {"snow", "rain", "sparkle", "confetti"}
        )
        String type,

        @Min(0) @Max(500)
        @Schema(description = "화면에 표시될 파티클 개수 (0 ~ 500)", example = "50")
        int count
) {}