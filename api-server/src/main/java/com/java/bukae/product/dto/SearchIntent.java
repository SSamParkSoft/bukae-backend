package com.java.bukae.product.dto;

import java.util.List;

/**
 * [쇼핑 검색 의도 DTO]
 * AI가 분석한 결과를 바탕으로 외부 API 파라미터를 구성하는 데이터 객체입니다.
 */
public record SearchIntent(
        List<String> keywords, // 이전 호환성 유지 (Fallback)
        String koreanKeyword, // 쿠팡용 (국내 최적화)
        String englishKeyword, // 알리용 (글로벌 최적화)
        String sort, // 정렬 기준
        Integer minPrice, // 최소 가격
        Integer maxPrice, // 최대 가격
        Integer pageSize // 페이지당 결과 수
) {
    public String getCombinedKeywords() {
        return (keywords == null || keywords.isEmpty()) ? "" : String.join(" ", keywords);
    }
}