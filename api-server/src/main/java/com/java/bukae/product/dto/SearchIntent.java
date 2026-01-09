package com.java.bukae.product.dto;

import java.util.List;

/**
 * [쇼핑 검색 의도 DTO]
 * AI가 분석한 결과를 바탕으로 외부 API 파라미터를 구성하는 데이터 객체입니다.
 */
public record SearchIntent(
        List<String> keywords, // Legacy Fallback
        String koreanKeyword, // Legacy Single
        String englishKeyword, // Legacy Single
        List<KeywordPair> keywordPairs, // [NEW] 다양성 전략을 위한 멀티 키워드 그룹
        String sort,
        Integer minPrice,
        Integer maxPrice,
        Integer pageSize,
        List<Long> aliCategoryIds) {
    public record KeywordPair(String kr, String en) {
    }

    public String getCombinedKeywords() {
        return (keywords == null || keywords.isEmpty()) ? "" : String.join(" ", keywords);
    }
}