package com.java.bukae.product.dto;

import java.util.List;

public record SearchIntent(
        List<String> keywords,
        String mallType,
        String category,
        Integer maxPrice,
        Integer pageSize // ⭐️ 추가: 검색하고자 하는 상품 개수
) {
    // 정적 팩토리 메서드로 기본값 설정 가능
    public static SearchIntent of(List<String> keywords, Integer maxPrice) {
        return new SearchIntent(keywords, null, "Unknown", maxPrice, 20); // 기본 20개
    }
}