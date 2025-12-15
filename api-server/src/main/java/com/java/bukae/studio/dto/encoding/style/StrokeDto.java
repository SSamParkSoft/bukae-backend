package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;

@Schema(description = "텍스트/이미지 외곽선(Stroke) 설정")
public record StrokeDto(

        @Schema(description = "외곽선 사용 여부", example = "true")
        boolean enabled,

        @Pattern(regexp = "^#([A-Fa-f0-9]{6})$", message = "색상은 #RRGGBB 형식이어야 합니다.")
        @Schema(description = "외곽선 색상 (Hex Code)", example = "#FFFFFF")
        String color,

        @Min(0)
        @Schema(description = "외곽선 두께 (px)", example = "3")
        int width
) {}