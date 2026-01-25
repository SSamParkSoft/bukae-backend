package com.java.bukae.product.application;

import com.java.bukae.product.adapter.ShoppingAdapter;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ProductSearchFilter;
import com.java.bukae.product.service.SearchIntentService;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import com.java.bukae.user.entity.mall.UserMallConfig;
import com.java.bukae.user.repository.mall.UserMallConfigRepository;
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
 * <h2>상품 검색 파사드 (Product Search Facade)</h2>
 * <p>
 * 사용자 요청부터 외부 쇼핑몰 검색, 결과 집계 및 필터링까지의 전체 검색 흐름을 조정(Orchestrate)합니다.
 * </p>
 * 
 * <h3>Refactored for SRP</h3>
 * <ul>
 * <li><b>Intent Service:</b> AI 의도 분석 및 전략 수립 위임</li>
 * <li><b>Adapter Registry:</b> 쇼핑몰 어댑터 관리</li>
 * <li><b>Search Filter:</b> 결과 필터링 및 정제 위임</li>
 * </ul>
 */
@Slf4j
@Service
public class ProductSearchFacade {

    private final SearchIntentService intentService;
    private final ProductSearchFilter searchFilter;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final UserMallConfigRepository userMallConfigRepository;
    private final Executor apiExecutor;

    public ProductSearchFacade(
            SearchIntentService intentService,
            ProductSearchFilter searchFilter,
            ShoppingAdapterRegistry adapterRegistry,
            UserMallConfigRepository userMallConfigRepository,
            @Qualifier("apiExecutor") Executor apiExecutor) {
        this.intentService = intentService;
        this.searchFilter = searchFilter;
        this.adapterRegistry = adapterRegistry;
        this.userMallConfigRepository = userMallConfigRepository;
        this.apiExecutor = apiExecutor;
    }

    /**
     * 통합 상품 검색을 수행합니다.
     */
    public List<ProductResponse> search(ProductSearchRequest request, UUID userId) {
        final long startTime = System.currentTimeMillis();

        // 1. 사용자 설정 조회
        Map<MallType, String> userConfigMap = userMallConfigRepository.findAllByUserId(userId)
                .stream()
                .collect(Collectors.toMap(UserMallConfig::getMallType, UserMallConfig::getTrackingId));

        // 2. 검색 의도 분석 (Delegated)
        Map<MallType, SearchIntent> intentMap = intentService.resolveIntents(request);

        // 3. 어댑터 병렬 실행
        List<ShoppingAdapter> targetAdapters = getTargetAdapters(request.targetMall());

        List<CompletableFuture<List<ProductResponse>>> futures = targetAdapters.stream()
                .map(adapter -> CompletableFuture.supplyAsync(() -> {
                    try {
                        log.info("🧵 [상품검색] 실행 스레드 확인: {}", Thread.currentThread());

                        SearchIntent intent = intentMap.getOrDefault(adapter.getMallType(),
                                intentMap.get(MallType.COUPANG));

                        if (intent == null)
                            return List.<ProductResponse>of();

                        String trackingId = getEffectiveTrackingId(request, adapter.getMallType(), userConfigMap);

                        try {
                            List<ProductResponse> rawResults = adapter.search(intent, trackingId);

                            // 어댑터 결과 1차 필터링 (가격 등) - Delegated to Filter Service
                            return rawResults.stream()
                                    .filter(p -> searchFilter.isValidPriceRange(p, intent.minPrice(),
                                            intent.maxPrice()))
                                    .collect(Collectors.toList());

                        } catch (Exception ex) {
                            log.error("❌ [검색 실패] {} - Query({}): {}",
                                    adapter.getMallType(), request.query(), ex.getMessage());
                            return List.<ProductResponse>of();
                        }
                    } catch (Exception e) {
                        log.error("❌ [Async Error]", e);
                        return List.<ProductResponse>of();
                    }
                }, apiExecutor))
                .collect(Collectors.toList());

        // 4. 결과 집계
        List<ProductResponse> aggregatedResults = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .collect(Collectors.toList());

        // 5. 최종 필터링 및 정제 (Delegated)
        SearchIntent mainIntent = intentMap.values().stream().findFirst().orElseThrow();
        List<ProductResponse> finalResults = searchFilter.filterAndLimit(aggregatedResults, mainIntent);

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
}