package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.external.aliexpress.AliExpressClient;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import com.java.bukae.product.dto.aliexpress.AliSearchRawResponse;
import com.java.bukae.product.dto.SearchIntent;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 검색 실행기 (AliExpress Search Executor)</h2>
 * <p>
 * 실제 외부 API 통신을 수행하고, "어떻게 검색할 것인가(Strategy)"에 대한 책임을 가집니다.
 * </p>
 * 
 * <h3>주요 책임</h3>
 * <ul>
 * <li><b>검색 전략 수립:</b> 다중 키워드 분할(Split) 및 병렬 Task 생성</li>
 * <li><b>API 병렬 실행:</b> {@link CompletableFuture}를 사용한 비동기 호출</li>
 * <li><b>장애 격리:</b> 개별 Task 실패가 전체 검색에 영향을 주지 않도록 예외 처리</li>
 * </ul>
 */
@Slf4j
@Component
public class AliExpressSearchExecutor {

    private final AliExpressClient aliExpressClient;
    private final Executor apiExecutor;

    public AliExpressSearchExecutor(AliExpressClient aliExpressClient,
            @Qualifier("apiExecutor") Executor apiExecutor) {
        this.aliExpressClient = aliExpressClient;
        this.apiExecutor = apiExecutor;
    }

    /**
     * 검색 의도를 바탕으로 병렬 API 호출을 수행하여 원시 결과를 반환합니다.
     *
     * @param intent         검색 의도
     * @param userTrackingId 사용자 트래킹 ID
     * @return 수집된 Raw Items (중복 포함)
     */
    public List<AliSearchRawItem> execute(SearchIntent intent, String userTrackingId) {
        // [Task Generation] Parallel Split Strategy
        // 키워드를 하나로 뭉치지 않고, 상위 3개 키워드를 각각 병렬로 요청하여 Recall을 극대화합니다.
        List<String> targetKeywords = determineTargetKeywords(intent);

        List<Long> categoryIds = intent.aliCategoryIds();
        Long mainCategory = !CollectionUtils.isEmpty(categoryIds) ? categoryIds.get(0) : null;

        // Task 생성
        List<SearchTask> tasks = createSearchTasks(targetKeywords, mainCategory);

        log.info("🚀 [Ali Parallel] Multi-Keyword Strategy 시작: Keywords={} (Total Tasks: {})",
                targetKeywords, tasks.size());

        int fetchSizePerCall = 50; // Optimization: 1 page * 50 items

        // 병렬 실행
        List<CompletableFuture<List<AliSearchRawItem>>> futures = tasks.stream()
                .map(task -> CompletableFuture
                        .supplyAsync(() -> executeSearchTask(task, intent, fetchSizePerCall, userTrackingId),
                                apiExecutor))
                .collect(Collectors.toList());

        // 결과 취합 (Aggregation)
        return futures.stream()
                .map(CompletableFuture::join)
                .flatMap(List::stream)
                .collect(Collectors.toList());
    }

    private List<String> determineTargetKeywords(SearchIntent intent) {
        if (intent.keywords() != null && !intent.keywords().isEmpty()) {
            return intent.keywords().stream()
                    .filter(StringUtils::hasText)
                    .distinct()
                    .limit(3) // Top 3 keywords only
                    .collect(Collectors.toList());
        }
        return List.of(intent.koreanKeyword());
    }

    private List<SearchTask> createSearchTasks(List<String> keywords, Long categoryId) {
        List<SearchTask> tasks = new ArrayList<>();
        int maxPages = 1;

        for (String kw : keywords) {
            SearchIntent.KeywordPair pair = new SearchIntent.KeywordPair(kw, null);
            for (int page = 1; page <= maxPages; page++) {
                tasks.add(new SearchTask(pair, categoryId, page));
            }
        }
        return tasks;
    }

    private List<AliSearchRawItem> executeSearchTask(SearchTask task, SearchIntent baseIntent, int fetchSize,
            String trackingId) {
        try {
            List<Long> targetCats = task.categoryId() != null ? List.of(task.categoryId()) : null;

            // [Updated] Split Strategy Enforcement
            // 각 병렬 Task는 자신에게 할당된 키워드 하나만 검색해야 합니다.
            List<String> keywordsForClient = List.of(task.pair().kr());

            SearchIntent subIntent = new SearchIntent(
                    keywordsForClient,
                    task.pair().kr(),
                    null,
                    List.of(task.pair()),
                    baseIntent.sort(),
                    baseIntent.minPrice(),
                    baseIntent.maxPrice(),
                    fetchSize,
                    targetCats,
                    null);

            AliSearchRawResponse res = aliExpressClient.fetchFromAliApi(subIntent, trackingId, task.pageNo());
            return (res != null && res.getProducts() != null) ? res.getProducts() : Collections.emptyList();

        } catch (Exception e) {
            log.warn("⚠️ [Ali Task] 실패 (Kw: {}, Cat: {}): {}", task.pair().kr(), task.categoryId(), e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 내부적으로 사용하는 검색 작업 단위
     */
    private record SearchTask(SearchIntent.KeywordPair pair, Long categoryId, int pageNo) {
    }
}
