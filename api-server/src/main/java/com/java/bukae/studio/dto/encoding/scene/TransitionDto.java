package com.java.bukae.studio.dto.encoding.scene;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Min;

@Schema(description = "장면 전환(Transition) 효과 설정")
public record TransitionDto(

        @Schema(
                description = "전환 효과 타입",
                example = "fade",
                allowableValues = {"none", "fade", "slide", "zoom", "wipe", "rotate"}
        )
        String type,

        @Min(0)
        @Schema(description = "전환 효과 지속 시간 (초)", example = "0.5")
        double duration,

        @Schema(
                description = "진행 방향 (slide, wipe용)",
                example = "left",
                allowableValues = {"left", "right", "up", "down"}
        )
        String direction,

        @Schema(
                description = "가속도 함수 (Easing Function)",
                example = "easeInOut",
                allowableValues = {"linear", "easeIn", "easeOut", "easeInOut"}
        )
        String easing,

        @Schema(description = "확대/축소 비율 (zoom 효과용)", example = "1.2")
        Double scale,

        @Schema(description = "회전 각도 (rotate 효과용)", example = "90")
        Integer angle
) {}