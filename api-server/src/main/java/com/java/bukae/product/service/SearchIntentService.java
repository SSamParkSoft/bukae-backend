package com.java.bukae.product.service;

import com.java.bukae.external.aliexpress.service.AliCategoryService;
import com.java.bukae.external.gemini.service.GeminiShoppingClient;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;

/**
 * <h2>검색 의도 서비스 (Search Intent Service)</h2>
 * <p>
 * 사용자 요청을 분석하여 각 쇼핑몰에 적합한 검색 의도(Intent)를 생성합니다.
 * AI(Gemini)를 활용한 전략 수립과 Fallback 처리를 담당합니다.
 * </p>
 */
@Slf4j
@Service
public class SearchIntentService {

    private final GeminiShoppingClient geminiShoppingClient;
    private final AliCategoryService aliCategoryService;
    private final Executor apiExecutor;

    public SearchIntentService(
            GeminiShoppingClient geminiShoppingClient,
            AliCategoryService aliCategoryService,
            @Qualifier("apiExecutor") Executor apiExecutor) {
        this.geminiShoppingClient = geminiShoppingClient;
        this.aliCategoryService = aliCategoryService;
        this.apiExecutor = apiExecutor;
    }

    /**
     * 요청된 몰 타입에 따라 적절한 AI 분석 전략을 병렬로 수행합니다.
     */
    public Map<MallType, SearchIntent> resolveIntents(ProductSearchRequest request) {
        CompletableFuture<SearchIntent> coupangFuture = CompletableFuture.completedFuture(null);
        CompletableFuture<SearchIntent> aliFuture = CompletableFuture.completedFuture(null);

        // 1. 전략별 Future 생성
        if (request.targetMall() == MallType.ALL || request.targetMall() == MallType.COUPANG) {
            coupangFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    return geminiShoppingClient.analyzeCoupangStrategy(request.query());
                } catch (Exception e) {
                    log.error("⚠️ [Coupang AI 실패] Fallback 사용 in Parallel", e);
                    return createFallbackIntent(request.query());
                }
            }, apiExecutor);
        }

        if (request.targetMall() == MallType.ALL || request.targetMall() == MallType.ALI_EXPRESS) {
            aliFuture = CompletableFuture.supplyAsync(() -> {
                try {
                    // [DIP 적용] 카테고리 검색 결과(Data)를 먼저 준비하여 GeminiClient(Logic)에 주입
                    var scoredCandidates = aliCategoryService.searchSimilarCategories(request.query(), 10);
                    return geminiShoppingClient.analyzeAliStrategy(request.query(), scoredCandidates);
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

        // 안전장치: 결과가 비어있으면 Fallback 추가 (최소 Coupang)
        if (result.isEmpty()) {
            result.put(MallType.COUPANG, createFallbackIntent(request.query()));
        }

        return result;
    }

    private SearchIntent createFallbackIntent(String query) {
        return new SearchIntent(List.of(query), query, query,
                List.of(new SearchIntent.KeywordPair(query, query)), "VOLUME_DESC", null, null, null, null, null, null);
    }

    private SearchIntent mergeRequestWithIntent(SearchIntent aiIntent, ProductSearchRequest request) {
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
                aiIntent.aliCategoryIds(),
                aiIntent.negativeKeywords(),
                aiIntent.mustHaveKeywords());
    }
}
