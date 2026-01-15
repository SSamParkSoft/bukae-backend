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
        // 1. 검색 키워드 유효성 검사
        boolean hasKeywords = !CollectionUtils.isEmpty(intent.keywords());

        if (!hasKeywords) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            int requestedSize = intent.pageSize() != null ? intent.pageSize() : 20;
            // [Parallel Split] 카테고리별로 쪼개서 요청하므로, 단건 요청 사이즈는 줄여도 됨 (하지만 다양성을 위해 넉넉히)
            int fetchSizePerCall = 20;

            // 2. [Task Generation] 실행할 검색 작업 정의 (Merged Keyword x Category)
            // User Change: 모든 키워드를 공백으로 연결하여 하나의 쿼리로 요청 ("골프 골프채")
            // Adapter는 이미 전달받은 Intent의 keywords를 사용하여 병합 로직을 수행할 준비가 되어 있음 (Client 단에서 수행됨)
            // 여기서는 '대표 키워드'를 선정하여 Task를 만들어야 하는데,
            // Client가 intent.keywords() 전체를 보고 병합하므로, Task에는 Dummy Pair만 넘겨도 되거나,
            // 의미상 전체가 합쳐진 것을 명시적으로 넘기는 것이 좋음.

            List<Long> categoryIds = intent.aliCategoryIds();
            Long mainCategory = !CollectionUtils.isEmpty(categoryIds) ? categoryIds.get(0) : null;

            // [Important] Client의 fetchFromAliApi가 `intent.keywords()`를 보고 "골프 골프채"를 만듦.
            // executeSearchTask 메서드는 `task.pair().kr()`을 `subIntent`의 Keyword list로 주입함.
            // 따라서 여기서 `concatKeywords`를 만들어 태워야 함.

            String concatKeywords;
            if (intent.keywords() != null) {
                // 내부 공백 제거 후 결합 (Client 로직과 일관성 유지 or Client 로직에 위임)
                // Client가 intent.keywords()를 다시 parsing 하므로, 여기서는 원본 리스트를 그대로 가져가는게 맞음.
                // 하지만 executeSearchTask가 `SearchIntent`를 *새로* 만들기 때문에,
                // 거기 생성자에 들어갈 keywords 리스트가 중요함.
                concatKeywords = intent.keywords().stream()
                        .filter(org.springframework.util.StringUtils::hasText)
                        .map(k -> k.replace(" ", ""))
                        .collect(Collectors.joining(" "));
            } else {
                concatKeywords = intent.koreanKeyword();
            }

            // Task 생성을 위한 가상 Pair (EN은 사용 안함)
            SearchIntent.KeywordPair combinedPair = new SearchIntent.KeywordPair(concatKeywords, null);

            // [Deep Dive] 가장 확률 높은 카테고리에서 1~3페이지 깊게 탐색
            List<SearchTask> tasks = new ArrayList<>();
            int maxPages = 3;
            for (int page = 1; page <= maxPages; page++) {
                tasks.add(new SearchTask(combinedPair, mainCategory, page));
            }

            log.info("🚀 [Ali Parallel] Deep Pagination Strategy 시작: Pages 1~{} (Category: {})", maxPages,
                    mainCategory);

            // 3. [Parallel Execution]
            List<CompletableFuture<List<AliSearchRawItem>>> futures = tasks.stream()
                    .map(task -> CompletableFuture
                            .supplyAsync(() -> executeSearchTask(task, intent, fetchSizePerCall, userTrackingId)))
                    .collect(Collectors.toList());

            // 4. [Result Aggregation]
            List<AliSearchRawItem> allRawItems = new ArrayList<>();
            Map<Long, List<AliSearchRawItem>> itemsBySourceCategory = new LinkedHashMap<>(); // 카테고리별 결과 분리 저장

            List<List<AliSearchRawItem>> results = futures.stream()
                    .map(CompletableFuture::join)
                    .collect(Collectors.toList());

            // 결과 분류 (Merge Strategy를 위해)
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
            List<AliSearchRawItem> finalItems = mergedItems.stream()
                    .filter(distinctByKey(AliSearchRawItem::getProductId))
                    .collect(Collectors.toList());

            log.info("📦 [Ali Fetch] 병렬 병합 완료: {}건 (중복/필터 전 원본 합계: {}건)", finalItems.size(), allRawItems.size());

            // [Optimization] Fast-Fail with Negative Keywords (Text Filter)
            // AI가 예측한 'Noise' 키워드가 포함된 상품을 즉시 제거하여 AI 비용/시간 절약
            List<AliSearchRawItem> textFilteredItems;

            // [Optimization 1] Must-Have Keywords (Intersection Filter)
            // AI가 지정한 필수 키워드가 하나라도 없으면 제거 (AND 조건) - 'Loose OR' 보완
            List<String> mustHaveKeywords = intent.mustHaveKeywords();
            List<AliSearchRawItem> mustHavePassedItems;

            if (!CollectionUtils.isEmpty(mustHaveKeywords)) {
                mustHavePassedItems = finalItems.stream()
                        .filter(item -> {
                            String title = item.getProductTitle().toLowerCase();
                            // 모든 필수 키워드가 포함되어야 함 (AND)
                            for (String required : mustHaveKeywords) {
                                if (!title.contains(required.toLowerCase())) {
                                    return false;
                                }
                            }
                            return true;
                        })
                        .collect(Collectors.toList());

                int removedCount = finalItems.size() - mustHavePassedItems.size();
                if (removedCount > 0) {
                    log.info("🛡️ [Must-Have Filter] 필수 키워드{} 미포함 상품 {}개 제거 (남은 상품: {})",
                            mustHaveKeywords, removedCount, mustHavePassedItems.size());
                }
            } else {
                mustHavePassedItems = finalItems;
            }

            // [Optimization 2] Fast-Fail with Negative Keywords (Text Filter)
            List<String> negativeKeywords = intent.negativeKeywords();

            if (!CollectionUtils.isEmpty(negativeKeywords)) {
                textFilteredItems = mustHavePassedItems.stream()
                        .filter(item -> {
                            String title = item.getProductTitle().toLowerCase();
                            // 하나라도 포함되면 제거 (Fail)
                            for (String noise : negativeKeywords) {
                                if (title.contains(noise.toLowerCase())) {
                                    return false;
                                }
                            }
                            return true;
                        })
                        .collect(Collectors.toList());

                int removedCount = mustHavePassedItems.size() - textFilteredItems.size();
                if (removedCount > 0) {
                    log.info("⚡ [Text Filter] 부정 키워드{}로 {}개 상품 즉시 제거 (남은 상품: {})",
                            negativeKeywords, removedCount, textFilteredItems.size());
                }
            } else {
                textFilteredItems = mustHavePassedItems;
            }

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
                            textFilteredItems.size() - validItems.size(),
                            textFilteredItems.size() - validItems.size()); // Typo fix: Log logic correct
                }
            } else {
                validItems = textFilteredItems;
            }

            // 7. [Diversity] 세부 카테고리(2nd Level) 믹스 (마지막 터치)
            // 이미 상위 레벨에서 섞였지만, 같은 카테고리 내에서 특정 품목 쏠림 방지
            List<AliSearchRawItem> diversifiedItems = diversifyBySubCategory(validItems);

            return diversifiedItems.stream()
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
            List<String> keywordsForClient = baseIntent.keywords();
            if (keywordsForClient == null || keywordsForClient.isEmpty()) {
                keywordsForClient = List.of(task.pair().kr());
            }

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
     * 상품 리스트를 세부 카테고리(2nd Level) 기준으로 그룹핑한 뒤,
     * 각 그룹에서 순차적으로 하나씩 꺼내어(Round-Robin) 재정렬합니다.
     * 목적: 특정 카테고리(예: 건어물)가 상위권을 독점하는 것 방지.
     */
    private List<AliSearchRawItem> diversifyBySubCategory(List<AliSearchRawItem> items) {
        if (items.isEmpty())
            return items;

        // [Randomization] 상위권 내에서는 순서를 섞어서 매번 새로운 느낌을 줌
        // 단, Fair Merge된 순서(카테고리 비율)를 너무 해치지 않게 주의해야 함.
        // 여기서는 같은 그룹(세부 카테고리) 내에서만 섞이도록 하는게 좋겠지만,
        // 전체 Shuffle 후 재배치 전략을 유지합니다 (어차피 Round-Robin으로 다시 정렬됨)
        List<AliSearchRawItem> shuffledInput = new ArrayList<>(items);
        // Collections.shuffle(shuffledInput); // [Disable] 상위 레벨의 Fair Merge 순서를 존중하기
        // 위해 셔플 제거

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

        log.info("🔀 [Ali Diversity] {}건 -> {}개 서브 카테고리 믹스 완료",
                items.size(), categoryGroups.size());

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