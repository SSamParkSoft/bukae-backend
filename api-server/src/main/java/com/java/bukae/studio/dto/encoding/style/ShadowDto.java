package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Schema(description = "그림자(Drop Shadow) 효과 설정")
public record ShadowDto(

        @Schema(description = "그림자 사용 여부", example = "true")
        boolean enabled,

        @Pattern(regexp = "^#([A-Fa-f0-9]{6})$", message = "색상은 #RRGGBB 형식이어야 합니다.")
        @Schema(description = "그림자 색상 (Hex Code)", example = "#000000")
        String color,

        @Min(0)
        @Schema(description = "흐림 정도 (Blur Radius, px)", example = "10")
        int blur,

        @Schema(description = "가로 거리 (Offset X, px)", example = "5")
        int offsetX,

        @Schema(description = "세로 거리 (Offset Y, px)", example = "5")
        int offsetY
) {}