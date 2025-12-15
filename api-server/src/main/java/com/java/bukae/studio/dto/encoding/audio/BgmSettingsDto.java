package com.java.bukae.studio.dto.encoding.audio;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

@Schema(description = "배경음악(BGM) 상세 설정")
public record BgmSettingsDto(

        @Schema(description = "BGM 사용 여부", example = "true")
        boolean enabled,

        @Schema(description = "템플릿 ID (로깅 및 프리셋용)", example = "cheerful_pop_01")
        String templateId,

        @Schema(description = "음원 파일 URL (Supabase/S3)", example = "https://cdn.supabase.co/music/happy_bgm.mp3")
        String url,

        @Min(0) @Max(1)
        @Schema(description = "볼륨 (0.0 ~ 1.0)", example = "0.5")
        float volume,

        @Schema(description = "페이드 인 지속 시간 (초)", example = "2.0")
        float fadeIn,

        @Schema(description = "페이드 아웃 지속 시간 (초)", example = "2.0")
        float fadeOut
) {}