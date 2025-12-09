package com.java.bukae.studio.dto.encoding.audio;

public record VoiceSettingsDto(
        // TTS 사용 여부
        boolean enabled,

        // 기본 목소리 템플릿 ID (예: "male_calm")
        String templateId,

        // 전체 목소리 볼륨 (0.0 ~ 1.0)
        float volume
) {}