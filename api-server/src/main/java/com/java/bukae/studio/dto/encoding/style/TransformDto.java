package com.java.bukae.studio.dto.encoding.style;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@Schema(description = "레이어 위치 및 변환(Transform) 정보")
public record TransformDto(

        @Schema(description = "X 좌표 (픽셀)", example = "540")
        double x,

        @Schema(description = "Y 좌표 (픽셀)", example = "960")
        double y,

        @Schema(description = "너비 (Width, 픽셀)", example = "1000")
        double width,

        @Schema(description = "높이 (Height, 픽셀)", example = "800")
        double height,

        @Schema(description = "가로 확대 배율 (1.0 = 원본)", example = "1.0")
        double scaleX,

        @Schema(description = "세로 확대 배율 (1.0 = 원본)", example = "1.0")
        double scaleY,

        @Schema(description = "회전 각도 (Radian 단위)", example = "0.0")
        double rotation,

        @Valid
        @Schema(description = "변환 기준점 (Anchor Point)")
        AnchorDto anchor
) {}