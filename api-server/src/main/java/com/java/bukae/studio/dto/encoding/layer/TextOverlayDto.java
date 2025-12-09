package com.java.bukae.studio.dto.encoding.layer;

import com.java.bukae.studio.dto.encoding.style.*;

public record TextOverlayDto(
        String content,       // 자막 내용
        boolean visible,      // 표시 여부
        FontDto font,         // 폰트 설정
        String color,         // 글자 색상 (#FFFFFF)
        StrokeDto stroke,     // 외곽선
        ShadowDto shadow,     // 그림자
        DecorationDto decoration, // 꾸미기
        String alignment,     // 정렬 (left, center, right)
        TransformDto transform // 위치 정보
) {}