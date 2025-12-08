package com.java.bukae.studio.dto.encoding.audio;

// 전체 오디오 설정
public record AudioSettingsDto(
        // 배경음악 설정
        BgmSettingsDto bgm,

        // 음성(TTS) 전역 설정
        VoiceSettingsDto voice
) {}
