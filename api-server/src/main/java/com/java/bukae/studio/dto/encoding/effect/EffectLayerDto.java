package com.java.bukae.studio.dto.encoding.effect;

public record EffectLayerDto(
        // 발광 효과
        GlowEffectDto glow,

        // 파티클(입자) 효과
        ParticleEffectDto particles
) {}