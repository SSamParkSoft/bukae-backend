package com.java.bukae.studio.dto.encoding.scene;

import com.java.bukae.studio.dto.encoding.audio.VoiceLayerDto;
import com.java.bukae.studio.dto.encoding.effect.EffectLayerDto;
import com.java.bukae.studio.dto.encoding.layer.ImageLayerDto;
import com.java.bukae.studio.dto.encoding.layer.TextOverlayDto;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;

@Schema(description = "영상 씬(Scene) 상세 설정")
public record SceneDto(

        @Schema(description = "씬 고유 ID (프론트 관리용)", example = "1") int sceneId,

        @Schema(description = "재생 순서 (0부터 시작)", example = "0") int order,

        @Min(0) @Schema(description = "씬 지속 시간 (초 단위)", example = "5.0") double duration,

        @Valid @Schema(description = "장면 전환 효과 (이전 씬 -> 현재 씬)") TransitionDto transition,

        @Valid @Schema(description = "배경 이미지 설정") ImageLayerDto image,

        @Valid @Schema(description = "배경 비디오 설정 (User Upload)") VideoLayerDto video,

        @Valid @Schema(description = "자막 텍스트 설정") TextOverlayDto text,

        @Valid @Schema(description = "씬 전용 음성(TTS) 설정") VoiceLayerDto voice,

        @Valid @Schema(description = "특수 효과 (파티클, 발광)") EffectLayerDto effects,

        @Valid @Schema(description = "효과음 설정") SoundEffectDto soundEffect) {
}