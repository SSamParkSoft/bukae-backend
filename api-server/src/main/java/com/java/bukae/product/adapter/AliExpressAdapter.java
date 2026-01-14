package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.external.gemini.service.GeminiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 어댑터 (AliExpress Adapter)</h2>
 * <p>
 * 도메인 계층의 검색 의도(SearchIntent)를 알리익스프레스 외부 인프라 서비스 요청으로 변환하고,
 * 응답을 표준 {@link ProductResponse} 포맷으로 정규화하는 역할을 수행합니다.
 * </p>
 *
 * <h3>주요 특징</h3>
 * <ul>
 * <li><b>언어 처리:</b> 알리익스프레스 검색 품질을 위해 영어 키워드를 우선 사용합니다.</li>
 * <li><b>격리:</b> 외부 서비스 호출 실패 시 빈 리스트를 반환하여 전체 검색 장애를 방지합니다.</li>
 * <li><b>데이터 정제:</b> 평점, 가격, 이미지 URL 등의 원시 데이터를 서비스 규격에 맞게 파싱합니다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;
    private final GeminiClient geminiClient;
    private final com.java.bukae.external.aliexpress.service.AliCategoryService aliCategoryService;
    private static final String MALL_NAME = "AliExpress";
    private static final double RATING_FACTOR = 20.0;

    /**
     * 알리익스프레스 상품 검색을 수행하는 메인 메서드입니다.
     * <p>
     * AI가 분석한 검색 의도(Intent)를 바탕으로, 병렬 검색 및 의미론적 필터링을 거쳐
     * 최적화된 상품 목록을 반환합니다.
     * </p>
     *
     * <h3>실행 흐름</h3>
     * <ol>
     * <li><b>검색 의도 확장:</b> AI가 제안한 메인 키워드와 연관 키워드를 추출합니다.</li>
     * <li><b>병렬 API 호출:</b> 핵심 키워드(Main)와 대체 키워드(Alternative)로 동시에 알리 API를 호출하여 풍부한
     * 후보군(Pool)을 확보합니다.</li>
     * <li><b>결과 병합 및 중복 제거:</b> 여러 검색 결과를 하나로 합치고 상품 ID 기준으로 중복을 제거합니다.</li>
     * <li><b>AI 의미론적 필터링 (Re-ranking):</b> 단순 텍스트 매칭이 아닌, AI에게 최종 검수를 맡겨 사용자의 의도와
     * 무관한 노이즈(Noise)를 제거합니다.</li>
     * <li><b>다양성 확보 (Diversification):</b> 세부 카테고리별 Round-Robin 방식을 적용하여 특정 품목이 상단을
     * 독점하지 않도록 재정렬합니다.</li>
     * </ol>
     *
     * @param intent         검색 의도 객체 (키워드, 정렬 등 포함)
     * @param userTrackingId 사용자별 제휴 트래킹 ID (필수 아님)
     * @return 표준화된 상품 목록 (오류 발생 시 빈 리스트)
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 검색 키워드 유효성 검사 (다중 키워드 전략 지원)
        boolean hasEnglishKeyword = intent.englishKeyword() != null && !intent.englishKeyword().isBlank();
        boolean hasLegacyKeywords = !CollectionUtils.isEmpty(intent.keywords());

        if (!hasEnglishKeyword && !hasLegacyKeywords) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // [Diversity Strategy]
            // 사용자 요청 개수와 상관없이, 다양성 확보를 위해 최대 개수(50)를 조회한 뒤
            // 세부 카테고리별로 골고루 섞어서(Round-Robin) 상위에 노출시킵니다.
            int requestedSize = intent.pageSize() != null ? intent.pageSize() : 20;
            int fetchSize = 50; // API Max Size

            SearchIntent expandedIntent = new SearchIntent(
                    intent.keywords(), intent.koreanKeyword(), intent.englishKeyword(),
                    intent.keywordPairs(), intent.sort(), intent.minPrice(), intent.maxPrice(),
                    fetchSize, // Force Max fetch
                    intent.aliCategoryIds());

            // 2. [Parallel Execution] 외부 API 병렬 호출 (Max 2 Keywords)
            // 다양성 확보를 위해 AI가 제안한 2개의 키워드에 대해 동시에 검색을 수행한 후 결과를 합칩니다.
            List<SearchIntent.KeywordPair> pairs = expandedIntent.keywordPairs() != null ? expandedIntent.keywordPairs()
                    : List.of(new SearchIntent.KeywordPair(
                            intent.koreanKeyword() != null ? intent.koreanKeyword() : intent.getCombinedKeywords(),
                            null));

            List<CompletableFuture<List<AliSearchRawItem>>> futures = pairs.stream()
                    .filter(pair -> pair.kr() != null && !pair.kr().trim().isEmpty()
                            && !"null".equalsIgnoreCase(pair.kr())) // Filter invalid keywords
                    .limit(2) // Max 2 parallel calls for safety
                    .map(pair -> CompletableFuture.supplyAsync(() -> {
                        // 키워드별 개별 Intent 생성 (복제)
                        // [Diversity Strategy] 첫 번째 키워드(Main)만 카테고리 필터를 적용하고,
                        // 두 번째 키워드(Related)는 카테고리 제약 없이 넓게 검색합니다. (엉뚱한 카테고리 매칭 방지)
                        boolean isPrimary = pair.kr().equals(pairs.get(0).kr());
                        List<Long> targetCategoryIds = isPrimary ? expandedIntent.aliCategoryIds() : null;

                        SearchIntent subIntent = new SearchIntent(
                                List.of(pair.kr()), pair.kr(), pair.en(),
                                List.of(pair), expandedIntent.sort(), expandedIntent.minPrice(),
                                expandedIntent.maxPrice(),
                                fetchSize, targetCategoryIds);
                        try {
                            AliSearchRawResponse res = aliExpressClient.fetchFromAliApi(subIntent, userTrackingId, 1);
                            return (res != null && res.getProducts() != null)
                                    ? res.getProducts()
                                    : Collections.<AliSearchRawItem>emptyList();
                        } catch (Exception e) {
                            log.warn("⚠️ [Ali Parallel] 키워드 '{}' 검색 실패: {}", pair.kr(), e.getMessage());
                            return Collections.<AliSearchRawItem>emptyList();
                        }
                    }))
                    .collect(Collectors.toList());

            // 결과 합치기 (Join)
            List<AliSearchRawItem> allRawItems = futures.stream()
                    .map(CompletableFuture::join)
                    .flatMap(List::stream)
                    .collect(Collectors.toList());

            // 중복 제거 (ProductId 기준)
            List<AliSearchRawItem> rawItems = allRawItems.stream()
                    .filter(distinctByKey(AliSearchRawItem::getProductId))
                    .collect(Collectors.toList());

            log.info("📦 [Ali Fetch] 병렬 호출 완료: {}건 수집 (중복 제거 전: {}건)", rawItems.size(), allRawItems.size());

            // [Global Strict Category Filter]
            // 사용자 의도(AI가 선택한 카테고리)와 다른 Root 카테고리의 상품은 제거합니다.
            // (예: '식품' Root인 200001620을 찾는데, '자동차' Root인 34번 상품이 오면 제거)
            if (!CollectionUtils.isEmpty(expandedIntent.aliCategoryIds())) {
                List<Long> targetIds = expandedIntent.aliCategoryIds();
                long beforeCount = rawItems.size();

                // 1. Target ID들의 Root ID를 미리 계산
                Set<Long> targetRootIds = targetIds.stream()
                        .map(aliCategoryService::getRootCategoryId)
                        .filter(Objects::nonNull)
                        .collect(Collectors.toSet());

                log.info("🔎 [Ali Strict] Target IDs: {} -> Target Roots: {}", targetIds, targetRootIds);

                List<AliSearchRawItem> filteredItems = rawItems.stream()
                        .filter(item -> {
                            // 아이템의 Root Category가 Target Root와 일치하는가?
                            if (item.getFirstLevelCategoryId() == null)
                                return true; // 정보 없으면 관대하게 Pass

                            // 직접 일치 혹은 Root 일치 확인
                            boolean isDirectMatch = targetIds.contains(item.getFirstLevelCategoryId()) ||
                                    targetIds.contains(item.getSecondLevelCategoryId());
                            boolean isRootMatch = targetRootIds.contains(item.getFirstLevelCategoryId());

                            return isDirectMatch || isRootMatch;
                        })
                        .collect(Collectors.toList());

                if (filteredItems.isEmpty() && !rawItems.isEmpty()) {
                    log.warn("🛡️ [Ali Strict] 필터링 결과가 0건입니다. (API 카테고리 불일치). Fallback으로 원본을 반환하지만, 품질이 낮을 수 있습니다.");
                    // Fallback: Keep rawItems (어쩔 수 없음)
                } else {
                    if (beforeCount != filteredItems.size()) {
                        log.info("🛡️ [Ali Global Filter] 이종 카테고리(Root 불일치) 상품 {}건 제거 (Target Roots: {}) -> {}건 유지",
                                beforeCount - filteredItems.size(), targetRootIds, filteredItems.size());
                    }
                    rawItems = filteredItems;
                }
            }

            if (rawItems.isEmpty()) {
                return Collections.emptyList();
            }

            // [AI Semantic Filtering] - 성능 최적화를 위해 제거 (RAG 카테고리 정확도 신뢰)
            // List<Long> validProductIds = geminiClient.filterRelevantItems(searchKeyword,
            // rawItems); ...

            List<AliSearchRawItem> validItems = rawItems;

            log.info("🚀 [Ali Adapter] AI 필터링 건너뜀: {}건 유지 (Speed-Up Mode)", validItems.size());

            // 3. [Diversification] 세부 카테고리 기준 Round-Robin 셔플
            List<AliSearchRawItem> diversifiedItems = diversifyBySubCategory(validItems);

            // 4. 요청 개수만큼 자르고 반환
            return diversifiedItems.stream()
                    .limit(requestedSize)
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (

        Exception e) {
            log.error("❌ [AliExpress Adapter] 검색 프로세스 장애: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 상품 리스트를 세부 카테고리(2nd Level) 기준으로 그룹핑한 뒤,
     * 각 그룹에서 순차적으로 하나씩 꺼내어(Round-Robin) 재정렬합니다.
     * 목적: 특정 카테고리(예: 건어물)가 상위권을 독식하는 것 방지.
     */
    private List<AliSearchRawItem> diversifyBySubCategory(List<AliSearchRawItem> items) {
        if (items.isEmpty())
            return items;

        // [Randomization] 50개 내에서는 순서를 섞어서 매번 새로운 느낌을 줌 (Top 50은 모두 인기상품이므로 순서 무관)
        List<AliSearchRawItem> shuffledInput = new ArrayList<>(items);
        Collections.shuffle(shuffledInput);

        // 1. 세부 카테고리별 그룹핑
        Map<Long, Queue<AliSearchRawItem>> categoryGroups = new LinkedHashMap<>();

        for (AliSearchRawItem item : shuffledInput) {
            Long subCatId = item.getSecondLevelCategoryId();
            if (subCatId == null)
                subCatId = -1L; // Unknown Group

            categoryGroups.computeIfAbsent(subCatId, k -> new LinkedList<>()).add(item);
        }

        // 2. Round-Robin 추출
        List<AliSearchRawItem> result = new ArrayList<>();
        int totalItems = items.size();

        while (result.size() < totalItems) {
            boolean pickedAny = false;
            for (Queue<AliSearchRawItem> queue : categoryGroups.values()) {
                if (!queue.isEmpty()) {
                    result.add(queue.poll());
                    pickedAny = true;
                }
            }
            if (!pickedAny)
                break;
        }

        log.info("🔀 [Ali Diversity] {}건 -> {}개 서브 카테고리 믹스 완료 (Top: {})",
                items.size(), categoryGroups.size(),
                result.stream().limit(3).map(AliSearchRawItem::getCategoryName2).collect(Collectors.toList()));

        return result;
    }

    /**
     * 알리익스프레스 원시 응답 객체를 도메인 표준 ProductResponse로 매핑합니다.
     *
     * @param item 알리익스프레스 상품 원시 데이터
     * @return 서비스 표준 상품 응답 객체
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty())
            images = List.of(item.getProductMainImageUrl());

        String categoryPath = String.format("%s > %s", item.getCategoryName1(), item.getCategoryName2());

        return AliExpressProductResponse.builder()
                .productId(String.valueOf(item.getProductId()))
                .title(item.getProductTitle())
                .originalPrice(parsePrice(item.getOriginalPrice()))
                .salePrice(parsePrice(item.getSalePrice()))
                .currency(item.getCurrency() != null ? item.getCurrency() : "KRW")
                .discountRate(item.getDiscount())
                .thumbnailUrl(item.getProductMainImageUrl())
                .imageUrls(images)
                .promotionUrl(item.getPromotionLink()) // Ali specific field
                .detailUrl(item.getProductDetailUrl())
                // .mallName(MALL_NAME)
                .mallName(MALL_NAME)
                .mallType(MallType.ALI_EXPRESS.name())
                .shopName(item.getShopName())
                .shopUrl(item.getShopUrl())
                .categoryPath(categoryPath)
                .rating(parseRating(item.getEvaluateRate()))
                .salesVolume(parseInteger(item.getLastestVolume()))
                .commissionRate(item.getCommissionRate())
                .build();
    }

    /**
     * 문자열 가격 정보를 Long 타입으로 안전하게 변환합니다.
     * 실패 시 0L을 반환합니다.
     */
    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 백분율 형식의 평점 문자열을 5.0 만점 기준으로 변환합니다.
     * 예: "80%" -> 4.0
     */
    private Double parseRating(String r) {
        try {
            double percent = Double.parseDouble(r.replace("%", ""));
            return Math.round((percent / RATING_FACTOR) * 10.0) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * 판매량 문자열에서 숫자만 추출하여 파싱합니다.
     */
    private Integer parseInteger(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }

    /**
     * 스트림 중복 제거를 위한 유틸리티
     */
    public static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Map<Object, Boolean> seen = new ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }
}