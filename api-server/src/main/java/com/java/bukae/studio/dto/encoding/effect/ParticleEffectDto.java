package com.java.bukae.studio.dto.encoding.effect;

// 파티클 효과 상세
public record ParticleEffectDto(
        boolean enabled,
        String type,   // 타입 ("snow", "rain", "sparkle")
        int count      // 개수
) {}
