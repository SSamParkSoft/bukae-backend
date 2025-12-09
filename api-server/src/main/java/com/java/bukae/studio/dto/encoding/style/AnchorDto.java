package com.java.bukae.studio.dto.encoding.style;

public record AnchorDto(
        // X축 기준점 (0.0: 좌측, 0.5: 중앙, 1.0: 우측)
        double x,

        // Y축 기준점 (0.0: 상단, 0.5: 중앙, 1.0: 하단)
        double y
) {}