package com.java.bukae.studio.dto.encoding.effect;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;

@Schema(description = "영상 특수 효과 레이어 설정 (발광, 파티클)")
public record EffectLayerDto(

        @Valid
        @Schema(description = "발광(Glow) 효과 설정")
        GlowEffectDto glow,

        @Valid
        @Schema(description = "파티클(입자) 효과 설정 (눈, 비, 반짝임)")
        ParticleEffectDto particles
) {}