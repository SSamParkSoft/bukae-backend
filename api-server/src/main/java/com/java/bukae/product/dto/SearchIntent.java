package com.java.bukae.product.dto;

import java.util.List;

/**
 * <h2>검색 의도 객체 (Search Intent DTO)</h2>
 * <p>
 * AI(Gemini) 분석 결과와 사용자 요청 파라미터를 통합한 '검색 명세서'입니다.<br>
 * 각 쇼핑몰 어댑터는 이 객체를 기반으로 외부 API 호출 파라미터를 구성합니다.
 * </p>
 *
 * @param keywords       [Legacy] 레거시 호환성을 위한 단순 키워드 리스트
 * @param koreanKeyword  [Legacy] 단일 한국어 키워드 (Couapng 등에서 사용)
 * @param englishKeyword [Legacy] 단일 영어 키워드 (AliExpress 등에서 사용)
 * @param keywordPairs   [Core] 다중 검색 전략을 위한 키워드 쌍(한/영) 리스트 (Main, Alternative
 *                       등)
 * @param sort           정렬 기준 (예: VOLUME_DESC, PRICE_ASC)
 * @param minPrice       최소 가격 필터 (선택)
 * @param maxPrice       최대 가격 필터 (선택)
 * @param pageSize       페이지 당 요청 개수 (API Fetch Size)
 * @param aliCategoryIds [Targeting] 타겟팅할 알리익스프레스 카테고리 ID 목록 (Root or Sub)
 */
public record SearchIntent(
        List<String> keywords,
        String koreanKeyword,
        String englishKeyword,
        List<KeywordPair> keywordPairs,
        String sort,
        Integer minPrice,
        Integer maxPrice,
        Integer pageSize,
        List<Long> aliCategoryIds,
        List<String> negativeKeywords,
        List<String> mustHaveKeywords) {

    public SearchIntent(List<String> keywords, String koreanKeyword, String englishKeyword,
            List<KeywordPair> keywordPairs, String sort, Integer minPrice, Integer maxPrice, Integer pageSize,
            List<Long> aliCategoryIds, List<String> negativeKeywords) {
        this(keywords, koreanKeyword, englishKeyword, keywordPairs, sort, minPrice, maxPrice, pageSize, aliCategoryIds,
                negativeKeywords, null);
    }

    /**
     * 다국어 키워드 쌍 (Korean/English Pair)
     *
     * @param kr 한국어 키워드 (필수)
     * @param en 영어 키워드 (선택, 번역된 경우)
     */
    public record KeywordPair(String kr, String en) {
    }

    public String getCombinedKeywords() {
        return (keywords == null || keywords.isEmpty()) ? "" : String.join(" ", keywords);
    }
}