package com.java.bukae.product.dto;

import java.util.List;

/**
 * [쇼핑 검색 의도 DTO]
 * AI가 분석한 결과를 바탕으로 외부 API 파라미터를 구성하는 데이터 객체입니다.
 */
public record SearchIntent(
        List<String> keywords,     // 보강된 키워드 리스트 (예: ["Laptop", "Notebook"])
        String sort,               // 정렬 기준 (VOLUME_DESC, SALE_PRICE_ASC 등)
        Integer minPrice,          // 최소 가격 (액세서리 필터링용)
        Integer maxPrice,          // 최대 가격
        Integer pageSize           // 페이지당 결과 수
) {
    // API 호출 시 키워드들을 공백으로 합쳐서 사용하기 위한 헬퍼 메서드
    public String getCombinedKeywords() {
        return (keywords == null || keywords.isEmpty()) ? "" : String.join(" ", keywords);
    }
}