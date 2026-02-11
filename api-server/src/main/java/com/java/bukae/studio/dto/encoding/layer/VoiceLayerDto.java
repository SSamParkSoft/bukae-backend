package com.java.bukae.studio.dto.encoding.layer;

import io.swagger.v3.oas.annotations.media.Schema;

@Schema(description = "씬(Scene)별 음성 레이어 설정")
public record VoiceLayerDto(

                @Schema(description = "음성 출력 여부", example = "true") boolean enabled,

                @Schema(description = "TTS 로 변환된 대본 텍스트", example = "이 제품은 정말 가볍습니다.") String text,

                @Schema(description = "씬 시작 후 재생 딜레이 (초)", example = "0.5") double startTime,

                @Schema(description = "(옵션) 유저가 직접 녹음/업로드한 음성 파일 URL", example = "https://cdn.supabase.co/user_voice/rec_001.mp3") String url) {
}