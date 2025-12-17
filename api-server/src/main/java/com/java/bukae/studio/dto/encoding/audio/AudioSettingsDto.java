package com.java.bukae.studio.dto.encoding.audio;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@Schema(description = "영상 오디오 전체 설정 (BGM + TTS)")
public record AudioSettingsDto(

        @Valid
        @Schema(description = "배경음악 설정")
        BgmSettingsDto bgm,

        @Valid
        @Schema(description = "음성(TTS) 전역 설정 (기본 목소리 등)")
        VoiceSettingsDto voice
) {}