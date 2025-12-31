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

        // 3. 대상 어댑터 추출 및 병렬 실행
        List<ShoppingAdapter> targetAdapters = getTargetAdapters(request.targetMall());

        List<CompletableFuture<List<ProductResponse>>> futures = targetAdapters.stream()
                .map(adapter -> CompletableFuture.supplyAsync(() -> {
                    String trackingId = getEffectiveTrackingId(request, adapter.getMallType(), userConfigMap);
                    return adapter.search(finalIntent, trackingId);
                }, apiExecutor).exceptionally(ex -> {
                    log.error("❌ [병렬 호출 실패] Mall: {} | 사유: {}", adapter.getMallType(), ex.getMessage());
                    return List.of();
                }))
                .toList();

        // 4. 결과 합산
        List<ProductResponse> totalResults = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .collect(Collectors.toList());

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
}