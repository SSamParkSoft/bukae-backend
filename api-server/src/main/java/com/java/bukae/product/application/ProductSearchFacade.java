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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * <h2>상품 검색 파사드 (Product Search Facade)</h2>
 * <p>
 * 사용자 요청부터 외부 쇼핑몰 검색, 결과 집계 및 필터링까지의 전체 검색 흐름을 조정(Orchestrate)합니다.
 * 복잡한 하위 시스템(AI 분석, 다중 어댑터 호출, 병렬 처리)을 캡슐화하여 클라이언트에게 단순화된 인터페이스를 제공합니다.
 * </p>
 *
 * <h3>주요 책임</h3>
 * <ul>
 * <li><b>사용자 설정 로드:</b> 사용자별 제휴 ID(Tracking ID) 설정을 조회하여 적용합니다.</li>
 * <li><b>AI 의도 분석:</b> Google Gemini를 활용하여 검색어의 의도(키워드 확장, 카테고리 등)를 분석합니다.</li>
 * <li><b>병렬 분산 검색:</b> 분석된 키워드 쌍(한/영)과 대상 쇼핑몰 어댑터들을 조합하여 비동기로 병렬 실행합니다.</li>
 * <li><b>결과 집계 및 가공:</b> 수집된 결과를 검증(가격, 중복)하고 셔플링을 통해 다양성을 확보한 뒤 반환합니다.</li>
 * </ul>
 */
@Slf4j
@Service
public class ProductSearchFacade {

    private final GeminiClient geminiClient;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final UserMallConfigRepository userMallConfigRepository;
    private final Executor apiExecutor;

    /**
     * 의존성 주입 생성자.
     *
     * @param geminiClient             AI 의도 분석 클라이언트
     * @param adapterRegistry          쇼핑몰 어댑터 레지스트리 (전략 패턴)
     * @param userMallConfigRepository 사용자 몰 설정 저장소
     * @param apiExecutor              외부 API 호출 전용 비동기 실행자 (스레드 풀)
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

    /**
     * 통합 상품 검색을 수행합니다.
     *
     * <p>
     * AI를 통한 키워드 확장은 사용자 경험을 위해 필수적이지만,
     * 외부 서비스(쇼핑몰 API) 장애나 지연에 강건해야 하므로 {@link CompletableFuture}를 사용하여 병렬 처리합니다.
     * </p>
     *
     * @param request 검색 요청 DTO (검색어, 페이징, 정렬 등)
     * @param userId  요청 사용자 ID (개인화 설정 조회용)
     * @return 통합 검색된 상품 목록 {@link ProductResponse}
     */
    public List<ProductResponse> search(ProductSearchRequest request, UUID userId) {
        final long startTime = System.currentTimeMillis();

        // 1. 사용자 설정 일괄 조회
        Map<MallType, String> userConfigMap = userMallConfigRepository.findAllByUserId(userId)
                .stream()
                .collect(Collectors.toMap(UserMallConfig::getMallType, UserMallConfig::getTrackingId));

        // 2. 검색 의도 병렬 분석 (Platform-Specific Strategy)
        Map<MallType, SearchIntent> intentMap = resolveIntentsInParallel(request);

        // 3. 대상 어댑터 및 키워드별 병렬 실행 (Diversity Strategy)
        List<ShoppingAdapter> targetAdapters = getTargetAdapters(request.targetMall());

        List<CompletableFuture<List<ProductResponse>>> futures = targetAdapters.stream()
                .flatMap(adapter -> {
                    // 해당 몰에 맞는 의도(Intent) 선택 (없으면 Coupang용 기본 Intent 사용 - 안전장치)
                    SearchIntent intent = intentMap.getOrDefault(adapter.getMallType(),
                            intentMap.get(MallType.COUPANG));
                    if (intent == null)
                        return Stream.empty(); // Should not happen

                    String trackingId = getEffectiveTrackingId(request, adapter.getMallType(), userConfigMap);

                    // 각 키워드 쌍에 대해 병렬 호출
                    List<SearchIntent.KeywordPair> pairsToSearch = intent.keywordPairs();
                    if (pairsToSearch == null || pairsToSearch.isEmpty()) {
                        pairsToSearch = List
                                .of(new SearchIntent.KeywordPair(intent.koreanKeyword(), intent.englishKeyword()));
                    }

                    return pairsToSearch.stream().map(pair -> CompletableFuture.supplyAsync(() -> {
                        // [Context Injection] 단일 키워드 검색을 위한 임시 의도 객체 생성
                        SearchIntent perKeywordIntent = new SearchIntent(
                                intent.keywords(),
                                pair.kr(),
                                pair.en(),
                                List.of(pair),
                                intent.sort(),
                                intent.minPrice(),
                                intent.maxPrice(),
                                intent.pageSize(),
                                intent.aliCategoryIds());

                        List<ProductResponse> rawResults = adapter.search(perKeywordIntent, trackingId);

                        // [방어 로직] 가격 검증 및 개수 제한
                        return rawResults.stream()
                                .filter(product -> isValidPriceRange(product, intent.minPrice(), intent.maxPrice()))
                                .limit(intent.pageSize() != null ? intent.pageSize() : 10)
                                .collect(Collectors.toList());

                    }, apiExecutor).exceptionally(ex -> {
                        log.error("❌ [검색 실패] {} - Keyword({}/{}): {}",
                                adapter.getMallType(), pair.kr(), pair.en(), ex.getMessage());
                        return List.of();
                    }));
                })
                .toList();

        // 4. 결과 합산 및 셔플 (다양성 믹스)
        List<ProductResponse> totalResults = futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .filter(distinctByKey(ProductResponse::productId)) // 중복 제거
                .collect(Collectors.toList());

        // [UX] 카테고리 쏠림 방지를 위해 랜덤 셔플
        Collections.shuffle(totalResults);

        // [Hard Cap] 최종 결과 개수 제한
        SearchIntent mainIntent = intentMap.values().iterator().next(); // Any intent for page size
        List<ProductResponse> finalResults = totalResults.stream()
                .limit(mainIntent.pageSize() != null ? mainIntent.pageSize() : 40)
                .collect(Collectors.toList());

        log.info("✅ [검색 완료] 총 건수: {} | 소요시간: {}ms", finalResults.size(), System.currentTimeMillis() - startTime);
        return finalResults;
    }

    /**
     * 현재 요청과 몰 타입에 맞는 유효한 추적 ID(Tracking ID)를 결정합니다.
     * <p>
     * 우선순위:
     * 1. 요청 파라미터로 직접 전달된 ID (단, 요청 대상 몰과 현재 몰이 일치할 때)
     * 2. 사용자가 사전에 설정해둔 ID (DB 조회)
     * </p>
     */
    private String getEffectiveTrackingId(ProductSearchRequest request, MallType currentMall,
            Map<MallType, String> configMap) {
        if (request.targetMall() == currentMall && StringUtils.hasText(request.userTrackingId())) {
            return request.userTrackingId();
        }
        return configMap.get(currentMall);
    }

    /**
     * 검색 대상이 되는 쇼핑몰 어댑터 목록을 반환합니다.
     *
     * @param targetMall 요청된 대상 몰 타입 (ALL인 경우 전체 어댑터 반환)
     * @return 실행할 어댑터 리스트
     */
    private List<ShoppingAdapter> getTargetAdapters(MallType targetMall) {
        if (targetMall == MallType.ALL) {
            return adapterRegistry.getAllAdapters();
        }
        return List.of(adapterRegistry.getAdapter(targetMall));
    }

    /**
     * 요청된 몰 타입에 따라 적절한 AI 분석 전략을 병렬로 수행합니다.
     */
    private Map<MallType, SearchIntent> resolveIntentsInParallel(ProductSearchRequest request) {
        CompletableFuture<SearchIntent> coupangFuture = CompletableFuture.completedFuture(null);
        CompletableFuture<SearchIntent> aliFuture = CompletableFuture.completedFuture(null);

        // 1. 전략별 Future 생성
        if (request.targetMall() == MallType.ALL || request.targetMall() == MallType.COUPANG) {
            coupangFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return geminiClient.analyzeCoupangStrategy(request.query());
                } catch (Exception e) {
                    log.error("⚠️ [Coupang AI 실패] Fallback 사용 in Parallel", e);
                    return createFallbackIntent(request.query());
                }
            }, apiExecutor);
        }

        if (request.targetMall() == MallType.ALL || request.targetMall() == MallType.ALI_EXPRESS) {
            aliFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return geminiClient.analyzeAliStrategy(request.query());
                } catch (Exception e) {
                    log.error("⚠️ [AliExpress AI 실패] Fallback 사용 in Parallel", e);
                    return createFallbackIntent(request.query());
                }
            }, apiExecutor);
        }

        // 2. 병렬 대기 및 병합
        CompletableFuture.allOf(coupangFuture, aliFuture).join();

        Map<MallType, SearchIntent> result = new ConcurrentHashMap<>();
        if (coupangFuture.join() != null) {
            result.put(MallType.COUPANG, mergeRequestWithIntent(coupangFuture.join(), request));
        }
        if (aliFuture.join() != null) {
            result.put(MallType.ALI_EXPRESS, mergeRequestWithIntent(aliFuture.join(), request));
        }
        return result;
    }

    private SearchIntent createFallbackIntent(String query) {
        return new SearchIntent(List.of(query), query, query,
                List.of(new SearchIntent.KeywordPair(query, query)), "VOLUME_DESC", null, null, null, null);
    }

    /**
     * AI 분석 결과와 사용자 요청 파라미터를 병합하여 최종 검색 의도를 생성합니다.
     */
    private SearchIntent mergeRequestWithIntent(SearchIntent aiIntent, ProductSearchRequest request) {
        // [Default PageSize Policy]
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
                finalPageSize,
                aiIntent.aliCategoryIds());
    }

    /**
     * 스트림의 요소 중 특정 키를 기준으로 중복을 제거하기 위한 Predicate를 생성합니다.
     * ConcurrentHashMap을 사용하여 스레드 안전성을 보장합니다.
     */
    private static <T> Predicate<T> distinctByKey(
            Function<? super T, ?> keyExtractor) {
        Map<Object, Boolean> seen = new ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }

    /**
     * 상품 가격이 사용자가 설정한 범위 내에 있는지 검증합니다.
     * 최대 가격의 경우 유연성을 위해 20%의 여유 범위(Buffer)를 둡니다.
     */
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