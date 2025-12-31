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

        // 3. 대상 어댑터 및 키워드별 병렬 실행 (다양성 확보)
        List<ShoppingAdapter> targetAdapters = getTargetAdapters(request.targetMall());

        List<CompletableFuture<List<ProductResponse>>> futures = targetAdapters.stream()
                .flatMap(adapter -> finalIntent.keywords().stream().map(keyword -> CompletableFuture.supplyAsync(() -> {
                    String trackingId = getEffectiveTrackingId(request, adapter.getMallType(), userConfigMap);
                    // 키워드별 개별 Intent 생성 (단건 검색)
                    // [최적화] 키워드가 여러 개(즉, 다양성 검색)일 경우, 각 검색당 pageSize를 2개로 제한하여 총 20개 내외를 맞춥니다.
                    // -> [수정] API 가격 필터가 불안정하여 Fallback(엉뚱한 가격)이 발생하므로, 넉넉히 10개를 가져와서 Java에서 직접 필터링
                    // 후 2개를 취합니다.
                    int optimizedPageSize = (finalIntent.keywords().size() > 1) ? 10 : finalIntent.pageSize();

                    SearchIntent subIntent = new SearchIntent(
                            List.of(keyword),
                            finalIntent.sort(),
                            finalIntent.minPrice(),
                            finalIntent.maxPrice(),
                            optimizedPageSize);

                    List<ProductResponse> rawResults = adapter.search(subIntent, trackingId);

                    // [방어 로직] API가 가격 필터를 무시하고 Fallback 결과를 줄 경우, Java에서 강력하게 재검증
                    return rawResults.stream()
                            .filter(product -> isValidPriceRange(product, finalIntent.minPrice(),
                                    finalIntent.maxPrice()))
                            .limit(finalIntent.keywords().size() > 1 ? 2 : 20) // 다양성 모드면 2개, 아니면 20개
                            .collect(Collectors.toList());

                }, apiExecutor).exceptionally(ex -> {
                    log.error("❌ [검색 실패] Mall: {}, Keyword: {} | 사유: {}", adapter.getMallType(), keyword,
                            ex.getMessage());
                    return List.of();
                })))
                .toList();

        // 4. 결과 합산 및 중복 제거 (Product ID 기준)
        // [중요] 여러 키워드로 검색 시 동일한 인기 상품이 중복되어 나올 수 있으므로 반드시 제거해야 합니다.
        List<ProductResponse> totalResults = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .filter(distinctByKey(ProductResponse::productId)) // 중복 제거
                .collect(Collectors.toList());

        // [UX] 카테고리가 뭉쳐서 나오지 않도록 랜덤 섞기 실 (예: 가습기, 발매트, 가습기...)
        Collections.shuffle(totalResults);

        log.info("✅ [검색 완료] 총 건수: {} | 소요시간: {}ms", totalResults.size(), System.currentTimeMillis() - startTime);
        return totalResults;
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
            return new SearchIntent(List.of(query), "VOLUME_DESC", null, null, 20);
        }
    }

    private SearchIntent mergeRequestWithIntent(SearchIntent aiIntent, ProductSearchRequest request) {
        return new SearchIntent(
                aiIntent.keywords(),
                aiIntent.sort(),
                aiIntent.minPrice(),
                aiIntent.maxPrice(),
                request.pageSize() != null ? request.pageSize() : aiIntent.pageSize());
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