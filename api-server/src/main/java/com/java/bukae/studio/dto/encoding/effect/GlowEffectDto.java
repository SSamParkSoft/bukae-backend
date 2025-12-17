package com.java.bukae.studio.dto.encoding.effect;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Schema(description = "발광(Glow) 효과 상세 설정")
public record GlowEffectDto(

        @Schema(description = "효과 적용 여부", example = "true")
        boolean enabled,

        @Pattern(regexp = "^#([A-Fa-f0-9]{6})$", message = "색상은 Hex 코드(#RRGGBB) 형식이어야 합니다.")
        @Schema(description = "발광 색상 (Hex Code)", example = "#FFFF00")
        String color,

        @Min(0) @Max(100)
        @Schema(description = "발광 강도 (0 ~ 100)", example = "10")
        int strength,

        @Min(0) @Max(200)
        @Schema(description = "퍼짐 거리 (Blur Radius, 픽셀 단위)", example = "20")
        int distance
) {}