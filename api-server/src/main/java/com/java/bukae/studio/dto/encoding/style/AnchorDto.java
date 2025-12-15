package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = "위치 기준점 (Anchor Point) - 0.0 ~ 1.0 비율 좌표")
public record AnchorDto(

        @Min(0) @Max(1)
        @Schema(description = "X축 기준점 (0.0: 좌측, 0.5: 중앙, 1.0: 우측)", example = "0.5")
        double x,

        @Min(0) @Max(1)
        @Schema(description = "Y축 기준점 (0.0: 상단, 0.5: 중앙, 1.0: 하단)", example = "0.5")
        double y
) {}