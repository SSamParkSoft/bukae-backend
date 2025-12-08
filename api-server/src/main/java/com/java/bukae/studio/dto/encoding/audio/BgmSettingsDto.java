package com.java.bukae.studio.dto.encoding.audio;

// 배경음악 상세 설정
public record BgmSettingsDto(
        // BGM 사용 여부
        boolean enabled,

        // 프론트엔드 템플릿 ID (로깅용)
        String templateId,

        // 음원 파일 S3 URL
        String url,

        // 볼륨 (0.0 ~ 1.0)
        float volume,

        // 페이드 인 시간 (초)
        float fadeIn,

        // 페이드 아웃 시간 (초)
        float fadeOut
) {}