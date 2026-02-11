package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Map;

@Schema(description = "이미지 모션(Movement) 효과 설정")
public record MotionDto(

                @Schema(description = "모션 타입 (pan, zoom, rotate, static)", example = "pan", allowableValues = {
                                "pan", "zoom", "rotate", "static" }) String type,

                @Schema(description = "효과 지속 시간 (초)", example = "5.0") double duration,

                @Schema(description = "시작 시간 (씬 내 상대 시간, 초)", example = "0.0") double start,

                @Schema(description = "모션 상세 파라미터 (direction, scaleFrom, scaleTo 등)") Map<String, Object> params,

                @Schema(description = "가속도 함수 (Easing Function)", example = "easeInOut", allowableValues = { "linear",
                                "easeIn",
                                "easeOut", "easeInOut" }) String easing) {
}
