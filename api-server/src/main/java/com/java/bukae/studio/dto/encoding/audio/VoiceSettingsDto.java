package com.java.bukae.studio.dto.encoding.audio;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = "TTS(음성) 전역 설정")
public record VoiceSettingsDto(

        @Schema(description = "TTS 사용 여부", example = "true")
        boolean enabled,

        @Schema(description = "기본 목소리 모델 ID", example = "ko_female_calm")
        String templateId,

        @Min(0) @Max(1)
        @Schema(description = "전체 목소리 볼륨 (0.0 ~ 1.0)", example = "1.0")
        float volume
) {}