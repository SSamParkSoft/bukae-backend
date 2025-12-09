package com.java.bukae.studio.dto.encoding.config;

public record RenderSettingsDto(
        // 해상도 정보 (Width x Height)
        ResolutionDto resolution,

        // 초당 프레임 수 (예: 30, 60)
        int fps,

        // 재생 배속 (1.0 = 정배속)
        double playbackSpeed,

        // 파일 포맷 (예: "mp4")
        String outputFormat,

        // 비디오 코덱 (예: "h264")
        String codec,

        // 비트레이트/화질 (예: "8M")
        String bitrate,

        // 기본 배경색 (이미지가 작을 때 뒤에 깔리는 색)
        String backgroundColor
) {}