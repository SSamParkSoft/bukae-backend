package com.java.bukae.studio.dto.encoding.config;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "영상 해상도 정보")
public record ResolutionDto(

        @Schema(description = "가로 픽셀 (Width)", example = "1080")
        int width,

        @Schema(description = "세로 픽셀 (Height)", example = "1920")
        int height
) {}