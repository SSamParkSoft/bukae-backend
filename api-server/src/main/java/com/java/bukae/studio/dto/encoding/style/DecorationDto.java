package com.java.bukae.studio.dto.encoding.style;

// 텍스트 장식 설정
public record DecorationDto(
        // 밑줄 여부
        boolean underline,

        // 이탤릭(기울임) 여부
        boolean italic
) {}