package com.java.bukae.studio.dto.encoding.audio;

// 씬 전용 음성(TTS) 레이어
public record VoiceLayerDto(
        // 사용 여부
        boolean enabled,

        // TTS 로 변환된 텍스트
        String text,

        // 씬 시작 후 재생 시작 시간 (딜레이, 초 단위)
        double startTime,

        // (선택) 직접 업로드한 음성 파일 URL
        String url
) {}