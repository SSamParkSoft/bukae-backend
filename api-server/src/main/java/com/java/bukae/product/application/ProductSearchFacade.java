package com.java.bukae.product.application;

import com.java.bukae.external.gemini.service.GeminiClient;
import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import com.java.bukae.user.entity.UserMallConfig;
import com.java.bukae.user.repository.UserMallConfigRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * <h2>상품 검색 파사드 (Facade)</h2>
 * <p>
 * 사용하지 않는 ObjectMapper를 제거하여 의존성을 최소화했습니다.
 * </p>
 */
@Slf4j
@Service
public class ProductSearchFacade {

    private final GeminiClient geminiClient;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final UserMallConfigRepository userMallConfigRepository;
    private final Executor apiExecutor;

    /**
     * 명시적 생성자 주입
     * 불필요한 필드를 제거하여 생명 주기가 단순해졌습니다.
     */
    public ProductSearchFacade(
            GeminiClient geminiClient,
            ShoppingAdapterRegistry adapterRegistry,
            UserMallConfigRepository userMallConfigRepository,
            @Qualifier("apiExecutor") Executor apiExecutor) {
        this.geminiClient = geminiClient;
        this.adapterRegistry = adapterRegistry;
        this.userMallConfigRepository = userMallConfigRepository;
        this.apiExecutor = apiExecutor;
    }

    public List<ProductResponse> search(ProductSearchRequest request, UUID userId) {
        final long startTime = System.currentTimeMillis();

        // 1. 사용자 설정 일괄 조회
        Map<MallType, String> userConfigMap = userMallConfigRepository.findAllByUserId(userId)
                .stream()
                .collect(Collectors.toMap(UserMallConfig::getMallType, UserMallConfig::getTrackingId));

        // 2. 검색 의도 확정
        SearchIntent aiIntent = analyzeIntentWithFallback(request.query());
        log.info("🛒 [AI 의도 분석 결과] Query='{}' -> Intent={}", request.query(), aiIntent);
        SearchIntent finalIntent = mergeRequestWithIntent(aiIntent, request);

        // 3. 대상 어댑터 및 키워드별 병렬 실행 (Diversity Strategy)
        List<ShoppingAdapter> targetAdapters = getTargetAdapters(request.targetMall());

        // [다양성 전략] AI가 제안한 모든 KeywordPair에 대해, 모든 Adapter를 병렬로 실행합니다.
        List<SearchIntent.KeywordPair> pairsToSearch = finalIntent.keywordPairs();
        if (pairsToSearch == null || pairsToSearch.isEmpty()) {
            // Fallback: Legacy Single Keyword if pairs missing
            pairsToSearch = List
                    .of(new SearchIntent.KeywordPair(finalIntent.koreanKeyword(), finalIntent.englishKeyword()));
        }

        List<CompletableFuture<List<ProductResponse>>> futures = pairsToSearch.stream()
                .flatMap(pair -> targetAdapters.stream().map(adapter -> CompletableFuture.supplyAsync(() -> {
                    String trackingId = getEffectiveTrackingId(request, adapter.getMallType(), userConfigMap);

                    // [Context Injection] 단일 키워드 검색을 위한 임시 의도 객체 생성 (Adapter는 단일 Intent를 기대함)
                    SearchIntent perKeywordIntent = new SearchIntent(
                            finalIntent.keywords(),
                            pair.kr(), // 쿠팡용
                            pair.en(), // 알리용
                            List.of(pair),
                            finalIntent.sort(),
                            finalIntent.minPrice(),
                            finalIntent.maxPrice(),
                            finalIntent.pageSize() // 각 키워드당 N개씩
                    );

                    List<ProductResponse> rawResults = adapter.search(perKeywordIntent, trackingId);

                    // [방어 로직] 가격 검증 및 개수 제한
                    return rawResults.stream()
                            .filter(product -> isValidPriceRange(product, finalIntent.minPrice(),
                                    finalIntent.maxPrice()))
                            .limit(finalIntent.pageSize() != null ? finalIntent.pageSize() : 10)
                            .collect(Collectors.toList());

                }, apiExecutor).exceptionally(ex -> {
                    log.error("❌ [검색 실패] Keyword({}/{}): {}", pair.kr(), pair.en(), ex.getMessage());
                    return List.of();
                })))
                .toList();

        // 4. 결과 합산 및 셔플 (다양성 믹스)
        List<ProductResponse> totalResults = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .filter(distinctByKey(ProductResponse::productId)) // 중복 제거
                .collect(Collectors.toList());

        // [UX] 카테고리 쏠림 방지를 위해 랜덤 셔플
        Collections.shuffle(totalResults);

        // [Hard Cap] 최종 결과 개수 제한 (User Request or System Default)
        // Over-fetching으로 품질을 확보한 뒤, 사용자가 원하는 개수만큼만 잘라서 반환합니다.
        List<ProductResponse> finalResults = totalResults.stream()
                .limit(finalIntent.pageSize() != null ? finalIntent.pageSize() : 40)
                .collect(Collectors.toList());

        log.info("✅ [검색 완료] 총 건수: {} | 소요시간: {}ms", finalResults.size(), System.currentTimeMillis() - startTime);
        return finalResults;
    }

    private String getEffectiveTrackingId(ProductSearchRequest request, MallType currentMall,
            Map<MallType, String> configMap) {
        if (request.targetMall() == currentMall && StringUtils.hasText(request.userTrackingId())) {
            return request.userTrackingId();
        }
        return configMap.get(currentMall);
    }

    private List<ShoppingAdapter> getTargetAdapters(MallType targetMall) {
        if (targetMall == MallType.ALL) {
            return adapterRegistry.getAllAdapters();
        }
        return List.of(adapterRegistry.getAdapter(targetMall));
    }

    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            return geminiClient.analyzeShoppingQuery(query);
        } catch (Exception e) {
            log.warn("⚠️ [AI 의도분석 실패] 폴백 모드 사용 | query='{}'", query);
            // Fallback: Use user query for single pair
            return new SearchIntent(List.of(query), query, query,
                    List.of(new SearchIntent.KeywordPair(query, query)), "VOLUME_DESC", null, null, null);
        }
    }

    private SearchIntent mergeRequestWithIntent(SearchIntent aiIntent, ProductSearchRequest request) {
        // [Default PageSize Policy]
        // 1. Frontend Request (Priority 1)
        // 2. System Default: 40 (Priority 2) - AI opinion is ignored.
        // * Over-fetching을 위해 API 호출 시에는 N배수로 요청하더라도, 최종 응답은 이 값으로 제한됩니다.
        int defaultPageSize = 40;
        int finalPageSize = request.pageSize() != null ? request.pageSize() : defaultPageSize;

        return new SearchIntent(
                aiIntent.keywords(),
                aiIntent.koreanKeyword(),
                aiIntent.englishKeyword(),
                aiIntent.keywordPairs(),
                aiIntent.sort(),
                aiIntent.minPrice(),
                aiIntent.maxPrice(),
                finalPageSize);
    }

    private static <T> java.util.function.Predicate<T> distinctByKey(
            java.util.function.Function<? super T, ?> keyExtractor) {
        java.util.Map<Object, Boolean> seen = new java.util.concurrent.ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }

    private boolean isValidPriceRange(ProductResponse product, Integer minPrice, Integer maxPrice) {
        try {
            // 가격 정보가 없으면 필터링하지 않음 (보수적 접근)
            if (product.salePrice() == null)
                return true;

            long price = product.salePrice();

            // 1. 최소 가격 검증 (엄격)
            if (minPrice != null && price < minPrice)
                return false;

            // 2. 최대 가격 검증 (유연함: 20% 정도 초과 허용하여 너무 빡빡하지 않게)
            // 예: 예산 4만원 -> 4.8만원까지는 봐줌
            if (maxPrice != null && price > (maxPrice * 1.2))
                return false;

            return true;
        } catch (Exception e) {
            return true;
        }
    }
}