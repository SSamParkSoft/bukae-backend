package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.external.gemini.service.GeminiShoppingClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * <h2>알리익스프레스 결과 처리기 (AliExpress Result Processor)</h2>
 * <p>
 * 수집된 원시 데이터에 대한 순수 비즈니스 로직(필터링, 정렬, 중복 제거)을 담당합니다.
 * 외부 IO 없이 메모리 상에서의 데이터 가공에 집중합니다.
 * </p>
 *
 * <h3>주요 책임</h3>
 * <ul>
 * <li><b>중복 제거:</b> Product ID 기준 유니크 필터링</li>
 * <li><b>AI 필터링:</b> 의미론적 불일치 상품 제거 (노이즈 필터링)</li>
 * <li><b>정렬 (Ranking):</b> 키워드 연관성 및 판매량 기반 최종 정렬</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressResultProcessor {

    private final GeminiShoppingClient geminiShoppingClient;

    /**
     * 원시 상품 목록을 비즈니스 규칙에 따라 가공합니다.
     *
     * @param rawItems 수집된 원시 상품 목록
     * @param intent   검색 의도
     * @return 가공된 최적화 상품 목록
     */
    public List<AliSearchRawItem> process(List<AliSearchRawItem> rawItems, SearchIntent intent) {
        // 1. 중복 제거 (ProductId)
        List<AliSearchRawItem> uniqueItems = rawItems.stream()
                .filter(distinctByKey(AliSearchRawItem::getProductId))
                .collect(Collectors.toList());

        log.info("📦 [Ali Process] 중복 제거 완료: {}건 (원본: {}건)", uniqueItems.size(), rawItems.size());

        // 2. 카테고리 일치 검증 (Optional)
        List<Long> categoryIds = intent.aliCategoryIds();
        Long mainCategory = (categoryIds != null && !categoryIds.isEmpty()) ? categoryIds.get(0) : null;

        if (mainCategory != null) {
            long mismatchCount = uniqueItems.stream()
                    .filter(item -> !isRelevantCategory(item, mainCategory))
                    .count();
            if (mismatchCount > 0) {
                log.info("ℹ️ [Category Check] 요청 카테고리({})와 다른 상품 {}건 발견 (필터링하지 않고 AI 검수 진행)",
                        mainCategory, mismatchCount);
            }
        }

        // 3. AI Semantic Filtering
        // 사용자 검색 의도(Query)와 상품명(Title)을 AI가 비교하여 의미적으로 관련 없는 상품을 제거합니다.
        List<AliSearchRawItem> validItems = applyAiFilter(uniqueItems, intent.koreanKeyword());

        // 4. [Re-ranking] Keyword Relevance > Sales Volume
        // SearchExecutor의 분할 전략에서 사용한 타겟 키워드들을 재구성하거나,
        // 단순화를 위해 intent의 메인 키워드들만 사용하여 정렬합니다.
        List<String> sortKeywords = (intent.keywords() != null) ? intent.keywords() : List.of(intent.koreanKeyword());

        return sortItemsByRelevance(validItems, sortKeywords);
    }

    private List<AliSearchRawItem> applyAiFilter(List<AliSearchRawItem> items, String query) {
        if (items == null || items.isEmpty())
            return items;

        try {
            // 1. AI에게 유효성 검사 요청 (필터링된 Item 리스트 반환)
            long startTime = System.currentTimeMillis();
            List<AliSearchRawItem> filtered = geminiShoppingClient.filterRelevantItems(query, items);

            // [Safety Net] AI가 모든 상품을 지워버렸다면? -> 과도한 필터링으로 간주하고 원본 복구
            if (filtered.isEmpty() && !items.isEmpty()) {
                log.warn("🚨 [AI Filter] 모든 상품이 필터링되었습니다. (기준: '{}') -> 과도한 필터링으로 판단되어 원본 {}건을 복구합니다.",
                        query, items.size());
                return items;
            }

            if (items.size() != filtered.size()) {
                log.info("🧹 [AI Filter] {}건 중 {}건이 의미적 불일치로 제거되었습니다. (소요: {}ms)",
                        items.size(), items.size() - filtered.size(), System.currentTimeMillis() - startTime);
            }
            return filtered;
        } catch (Exception e) {
            log.warn("⚠️ [Ali Process] AI 필터링 실패 (Fallback: 전체 허용): {}", e.getMessage());
            return items;
        }
    }

    private List<AliSearchRawItem> sortItemsByRelevance(List<AliSearchRawItem> items, List<String> keywords) {
        return items.stream()
                .sorted(Comparator.comparing((AliSearchRawItem item) -> {
                    // Priority 1: Title contains any target keyword (Lower is better/First)
                    boolean matches = false;
                    String title = (item.getProductTitle() != null) ? item.getProductTitle().toLowerCase() : "";

                    if (keywords != null) {
                        for (String kw : keywords) {
                            if (title.contains(kw.toLowerCase())) {
                                matches = true;
                                break;
                            }
                        }
                    }
                    return matches ? 0 : 1;
                }).thenComparing(AliSearchRawItem::getLastestVolume, Comparator.reverseOrder()))
                .collect(Collectors.toList());
    }

    private boolean isRelevantCategory(AliSearchRawItem item, Long targetCategoryId) {
        if (targetCategoryId == null)
            return true;
        return targetCategoryId.equals(item.getFirstLevelCategoryId()) ||
                targetCategoryId.equals(item.getSecondLevelCategoryId());
    }

    public static <T> Predicate<T> distinctByKey(Function<? super T, ?> keyExtractor) {
        Map<Object, Boolean> seen = new ConcurrentHashMap<>();
        return t -> seen.putIfAbsent(keyExtractor.apply(t), Boolean.TRUE) == null;
    }
}
