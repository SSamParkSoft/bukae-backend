package com.java.bukae.studio.dto.encoding.effect;

// 발광(Glow) 효과 상세
public record GlowEffectDto(
        boolean enabled,
        String color,
        int strength,  // 강도
        int distance   // 퍼짐 거리
) {}