package com.java.bukae.studio.dto.encoding.config;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@Schema(description = "영상 렌더링 설정 (해상도, 코덱, 포맷)")
public record RenderSettingsDto(

        @Valid
        @Schema(description = "해상도 설정 (Width x Height)")
        ResolutionDto resolution,

        @Schema(description = "초당 프레임 수 (FPS)", example = "30")
        int fps,

        @Schema(description = "재생 배속 (1.0 = 정배속)", example = "1.0")
        double playbackSpeed,

        @Schema(description = "출력 파일 포맷", example = "mp4")
        String outputFormat,

        @Schema(description = "비디오 코덱", example = "libx264")
        String codec,

        @Schema(description = "비트레이트 (화질 설정)", example = "8M")
        String bitrate,

        @Schema(description = "기본 배경색 (Hex Code)", example = "#000000")
        String backgroundColor
) {}