package com.java.bukae.studio.dto.encoding.style;

// 그림자 설정
public record ShadowDto(
        // 그림자 사용 여부
        boolean enabled,

        // 그림자 색상 (Hex Code)
        String color,

        // 흐림 정도 (Blur Radius)
        int blur,

        // 가로 거리 (Offset X)
        int offsetX,

        // 세로 거리 (Offset Y)
        int offsetY
) {}