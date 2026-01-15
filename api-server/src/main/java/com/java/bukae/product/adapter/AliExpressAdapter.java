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
    // private final com.java.bukae.external.aliexpress.service.AliCategoryService
    // aliCategoryService; // Unused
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
        // 1. 검색 키워드 유효성 검사
        boolean hasKeywords = !CollectionUtils.isEmpty(intent.keywords());

        if (!hasKeywords) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            int requestedSize = intent.pageSize() != null ? intent.pageSize() : 20;
            // [Parallel Split] 카테고리별로 쪼개서 요청하므로, 단건 요청 사이즈는 줄여도 됨 (하지만 다양성을 위해 넉넉히)
            // User Feedback: 3 pages * 20 items = 9 calls (Too many)
            // Optimization: 1 page * 50 items = 3 calls (Faster)
            int fetchSizePerCall = 50;

            // 2. [Task Generation] Parallel Split Strategy
            // 키워드를 하나로 뭉치지 않고, 상위 3개 키워드를 각각 병렬로 요청하여 Recall을 극대화합니다.

            // Client 로직에 위임하지 않고 Adapter 레벨에서 직접 키워드 분리
            List<String> targetKeywords;
            if (intent.keywords() != null && !intent.keywords().isEmpty()) {
                targetKeywords = intent.keywords().stream()
                        .filter(org.springframework.util.StringUtils::hasText)
                        .distinct()
                        .limit(3) // Top 3 keywords only
                        .collect(Collectors.toList());
            } else {
                targetKeywords = List.of(intent.koreanKeyword());
            }

            List<Long> categoryIds = intent.aliCategoryIds();
            Long mainCategory = !CollectionUtils.isEmpty(categoryIds) ? categoryIds.get(0) : null;

            // [Deep Dive] 각 키워드별로 1페이지 탐색 (Traffic 고려: 키워드당 1페이지 50개로 조정)
            // Keywords(3) x Pages(1) = 3 Requests (Optimized)
            List<SearchTask> tasks = new ArrayList<>();
            int maxPages = 1;

            for (String kw : targetKeywords) {
                // 각 키워드별로 독립적인 Pair 생성
                SearchIntent.KeywordPair pair = new SearchIntent.KeywordPair(kw, null);
                for (int page = 1; page <= maxPages; page++) {
                    tasks.add(new SearchTask(pair, mainCategory, page));
                }
            }

            log.info("🚀 [Ali Parallel] Multi-Keyword Strategy 시작: Keywords={} (Total Tasks: {})", targetKeywords,
                    tasks.size());

            // 3. [Parallel Execution]
            List<CompletableFuture<List<AliSearchRawItem>>> futures = tasks.stream()
                    .map(task -> CompletableFuture
                            .supplyAsync(() -> executeSearchTask(task, intent, fetchSizePerCall, userTrackingId)))
                    .collect(Collectors.toList());

            // 4. [Result Aggregation]
            List<AliSearchRawItem> allRawItems = new ArrayList<>();
            Map<Long, List<AliSearchRawItem>> itemsBySourceCategory = new LinkedHashMap<>();

            List<List<AliSearchRawItem>> results = futures.stream()
                    .map(CompletableFuture::join)
                    .collect(Collectors.toList());

            // 결과 분류
            for (int i = 0; i < tasks.size(); i++) {
                SearchTask task = tasks.get(i);
                List<AliSearchRawItem> taskResult = results.get(i);

                // Key: CategoryID (null이면 -1)
                Long key = task.categoryId() != null ? task.categoryId() : -1L;
                itemsBySourceCategory.computeIfAbsent(key, k -> new ArrayList<>()).addAll(taskResult);

                allRawItems.addAll(taskResult);
            }

            // 5. [Fair Merge] 카테고리(Source)별 Round-Robin
            // 단순히 섞는게 아니라, "Golf 결과 1개 -> Accessory 결과 1개 -> ..." 순으로 배치
            List<AliSearchRawItem> mergedItems = mergeResultsFairly(itemsBySourceCategory);

            // 6. 중복 제거 (ProductId)
            List<AliSearchRawItem> uniqueItems = mergedItems.stream()
                    .filter(distinctByKey(AliSearchRawItem::getProductId))
                    .collect(Collectors.toList());

            log.info("📦 [Ali Fetch] 병렬 병합 완료: {}건 (중복/필터 전 원본 합계: {}건)", uniqueItems.size(), allRawItems.size());

            // 7. [Category Consistency Check] - 사용자가 요청한 카테고리와 실제 반환된 상품의 카테고리 일치 여부 검증
            // (API가 키워드 연관성으로 다른 카테고리를 반환하는 경우를 방지)
            List<AliSearchRawItem> categoryFilteredItems;
            if (mainCategory != null) {
                categoryFilteredItems = uniqueItems.stream()
                        .filter(item -> isRelevantCategory(item, mainCategory))
                        .collect(Collectors.toList());

                int excludedCount = uniqueItems.size() - categoryFilteredItems.size();
                if (excludedCount > 0) {
                    log.info("🧹 [Category Filter] 요청 카테고리({})와 불일치하는 상품 {}건 제거 (남은 상품: {})",
                            mainCategory, excludedCount, categoryFilteredItems.size());
                }
            } else {
                categoryFilteredItems = uniqueItems;
            }

            List<AliSearchRawItem> finalItems = categoryFilteredItems;

            // [Optimization] Fast-Fail with Negative Keywords (Text Filter)
            // AI가 예측한 'Noise' 키워드가 포함된 상품을 즉시 제거하여 AI 비용/시간 절약
            List<AliSearchRawItem> textFilteredItems;

            // [Optimization 1 & 2] Text Filter (Must-Have / Negative) -> Removed as
            // GeminiClient returns empty lists
            // GeminiClient.analyzeAliStrategy sets negativeKeywords/mustHaveKeywords to
            // emptyList.
            // Dead code removal.
            textFilteredItems = finalItems;

            // [AI Semantic Filtering]
            // 사용자 검색 의도(Query)와 상품명(Title)을 AI가 비교하여 의미적으로 관련 없는 상품을 제거합니다.
            // (예: "골프채" 검색 시 "골프채 커버" 제거)
            List<AliSearchRawItem> validItems;
            if (!textFilteredItems.isEmpty()) {
                // 1. AI에게 유효성 검사 요청 (Product ID 리스트 반환)
                List<Long> validProductIds = geminiClient.filterRelevantItems(intent.koreanKeyword(),
                        textFilteredItems);
                Set<Long> validIdSet = new HashSet<>(validProductIds);

                // 2. 유효한 상품만 필터링
                validItems = textFilteredItems.stream()
                        .filter(item -> validIdSet.contains(item.getProductId()))
                        .collect(Collectors.toList());

                if (textFilteredItems.size() != validItems.size()) {
                    log.info("🧹 [AI Filter] {}건 중 {}건이 의미적 불일치로 제거되었습니다.",
                            textFilteredItems.size(),
                            textFilteredItems.size() - validItems.size());
                }
            } else {
                validItems = textFilteredItems;
            }

            // 7. [Re-ranking] Keyword Relevance > Sales Volume
            // Diversity Logic(diversifyBySubCategory)을 건너뛰고, 키워드 연관성 및 판매량 순으로 강력하게 정렬합니다.
            // (액세서리가 상단을 점령하는 문제 해결)

            // final 키워드 리스트 (Lambda용)
            List<String> finalTargetKeywords = targetKeywords;

            List<AliSearchRawItem> sortedItems = validItems.stream()
                    .sorted(Comparator.comparing((AliSearchRawItem item) -> {
                        // Priority 1: Title contains any target keyword (Lower is better/First)
                        boolean matches = false;
                        String title = item.getProductTitle().toLowerCase();
                        if (finalTargetKeywords != null) {
                            for (String kw : finalTargetKeywords) {
                                if (title.contains(kw.toLowerCase())) {
                                    matches = true;
                                    break;
                                }
                            }
                        }
                        return matches ? 0 : 1;
                    }).thenComparing(AliSearchRawItem::getLastestVolume, Comparator.reverseOrder()))
                    .collect(Collectors.toList());

            // 기존 diversifyBySubCategory는 Relevance 정렬을 깨뜨리므로 생략합니다.
            // List<AliSearchRawItem> diversifiedItems = diversifyBySubCategory(validItems);

            return sortedItems.stream()
                    .limit(requestedSize)
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            log.error("❌ [AliExpress Adapter] 검색 프로세스 장애: {}", e.getMessage(), e);
            return Collections.emptyList();
        }
    }

    private List<AliSearchRawItem> executeSearchTask(SearchTask task, SearchIntent baseIntent, int fetchSize,
            String trackingId) {
        try {
            // Task 맞춤형 Intent 생성
            List<Long> targetCats = task.categoryId() != null ? List.of(task.categoryId()) : null;

            // [Updated] 영어 키워드 로직 제거 -> 항상 한국어 키워드 사용
            // Client에 전달할 키워드 리스트를 결정합니다.
            // "골프", "골프채" 리스트를 그대로 전달해야 Client가 "골프 골프채"로 잘 합칩니다.
            // 만약 여기서 "골프 골프채" 문자열 하나로 줘버리면 Client가 공백을 제거해버립니다.
            // [Updated] Split Strategy Enforcement
            // 각 병렬 Task는 자신에게 할당된 키워드 하나만 검색해야 합니다.
            // baseIntent의 전체 키워드 리스트를 넘기면 Client가 다시 "A B C"로 결합할 위험이 있습니다.
            List<String> keywordsForClient = List.of(task.pair().kr());

            SearchIntent subIntent = new SearchIntent(
                    keywordsForClient, // Pass original list to preserve structure
                    task.pair().kr(),
                    null, // No EN
                    List.of(task.pair()), baseIntent.sort(), baseIntent.minPrice(),
                    baseIntent.maxPrice(),
                    fetchSize, targetCats, null);

            AliSearchRawResponse res = aliExpressClient.fetchFromAliApi(subIntent, trackingId, task.pageNo());
            List<AliSearchRawItem> items = (res != null && res.getProducts() != null) ? res.getProducts()
                    : Collections.emptyList();

            return items;
        } catch (Exception e) {
            log.warn("⚠️ [Ali Task] 실패 (Kw: {}, Cat: {}): {}", task.pair().kr(), task.categoryId(), e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 카테고리 소스별로 결과를 공평하게 섞습니다. (Round-Robin)
     * 목적: "액세서리" 카테고리 결과가 많다고 해서 상단을 독점하지 못하게 함.
     */
    private List<AliSearchRawItem> mergeResultsFairly(Map<Long, List<AliSearchRawItem>> groupedItems) {
        List<AliSearchRawItem> result = new ArrayList<>();
        List<Queue<AliSearchRawItem>> queues = groupedItems.values().stream()
                .map(list -> (Queue<AliSearchRawItem>) new LinkedList<>(list))
                .collect(Collectors.toList());

        int totalCount = groupedItems.values().stream().mapToInt(List::size).sum();

        while (result.size() < totalCount) {
            boolean picked = false;
            for (Queue<AliSearchRawItem> q : queues) {
                if (!q.isEmpty()) {
                    result.add(q.poll());
                    picked = true;
                }
            }
            if (!picked)
                break;
        }
        return result;
    }

    private record SearchTask(SearchIntent.KeywordPair pair, Long categoryId, int pageNo) {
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
     * 상품의 카테고리가 요청된 타겟 카테고리와 관련이 있는지 검증합니다.
     */
    private boolean isRelevantCategory(AliSearchRawItem item, Long targetCategoryId) {
        if (targetCategoryId == null)
            return true;

        // User Rule: 응답의 1차 또는 2차 카테고리 ID 중 하나라도 타겟 ID와 일치해야 함.
        return targetCategoryId.equals(item.getFirstLevelCategoryId()) ||
                targetCategoryId.equals(item.getSecondLevelCategoryId());
    }

    /**
     * 스트림 중복 제거를 위한 유틸리티
     */
    public static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Map<Object, Boolean> seen = new ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }
}