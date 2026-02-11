package com.java.bukae.studio.dto.encoding.audio;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Builder;

@Builder
@Schema(description = "효과음(Sound Effect) 설정")
public record SoundEffectDto(

                @Schema(description = "효과음 사용 여부", example = "true") boolean enabled,

                @Schema(description = "효과음 파일명 (로깅용)", example = "pop.mp3") String filename,

                @Schema(description = "효과음 URL (Supabase/S3)", example = "https://cdn.supabase.co/sound/pop.mp3") String url,

                @Min(0) @Schema(description = "효과음 시작 시간 (씬 시작 기준, 초 단위)", example = "0.5") double startTime,

                @Min(0) @Max(1) @Schema(description = "볼륨 (0.0 ~ 1.0)", example = "0.8") float volume) {
}
