package com.java.bukae.studio.dto.encoding.style;

// 폰트 설정
public record FontDto(
        // 폰트 패밀리 (예: "Pretendard", "Arial")
        String family,

        // 폰트 크기 (px 단위)
        int size,

        // 폰트 굵기 ("normal", "bold", "100"~"900")
        String weight,

        // 폰트 스타일 ("normal", "italic")
        String style
) {}
