package com.java.bukae.studio.dto.encoding.style;

public record TransformDto(
        double x,       // X 좌표
        double y,       // Y 좌표
        double width,   // 너비
        double height,  // 높이
        double scaleX,  // 가로 배율
        double scaleY,  // 세로 배율
        double rotation,// 회전 각도 (Radian)

        // 기준점 (0.0 ~ 1.0)
        AnchorDto anchor
) {}