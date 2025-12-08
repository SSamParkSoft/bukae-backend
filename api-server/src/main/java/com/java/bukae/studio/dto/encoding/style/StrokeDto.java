package com.java.bukae.studio.dto.encoding.style;

// 외곽선(테두리) 설정
public record StrokeDto(
        // 외곽선 사용 여부
        boolean enabled,

        // 외곽선 색상 (Hex Code)
        String color,

        // 외곽선 두께 (px)
        int width
) {}