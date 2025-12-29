package com.java.bukae.product.application;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.gemini.service.GeminiClient;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.ProductSearchRequest;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.service.ShoppingAdapterRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;

import java.util.List;
import java.util.UUID;

/**
 * <h2>상품 검색 파사드 (Facade)</h2>
 * <p>
 * AI 의도 분석 결과와 사용자의 명시적 요청 파라미터를 결합하여 최적의 검색 파라미터를 구성하고,
 * 해당 쇼핑몰 어댑터에 실행을 위임합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductSearchFacade {

    private final GeminiClient geminiClient;
    private final ShoppingAdapterRegistry adapterRegistry;
    private final ObjectMapper objectMapper;

    /**
     * 통합 상품 검색 실행
     */
    public List<ProductResponse> search(ProductSearchRequest request, UUID userId) {
        final long startTime = System.currentTimeMillis();
        log.info("🔍 [검색 프로세스 시작] userId={} | query='{}' | targetMall={}",
                userId, request.query(), request.targetMall());

        // 1. AI 의도 분석 수행 (Fallback 포함)
        SearchIntent aiIntent = analyzeIntentWithFallback(request.query());

        // 2. 검색 대상 몰 결정 (기본값: ALI_EXPRESS)
        MallType targetMall = (request.targetMall() != null) ? request.targetMall() : MallType.ALI_EXPRESS;

        // 3. 최종 검색 의도 확정 (AI 분석값 + 사용자 명시값 병합)
        SearchIntent finalIntent = mergeRequestWithIntent(aiIntent, request);

        log.info("🧠 [검색 의도 확정] userId={} | keywords={} | pageSize={} | sort={}",
                userId, finalIntent.getCombinedKeywords(), finalIntent.pageSize(), finalIntent.sort());

        try {
            // 4. 어댑터 위임 및 검색 수행
            List<ProductResponse> results = adapterRegistry
                    .getAdapter(targetMall)
                    .search(finalIntent, request.userTrackingId());

            // 5. 샘플 로그 및 성능 기록
            logSampleData(userId, results);
            log.info("✅ [검색 성공] userId={} | 결과건수={} | 소요시간={}ms",
                    userId, results.size(), System.currentTimeMillis() - startTime);

            return results;

        } catch (Exception e) {
            log.error("❌ [검색 엔진 오류] userId={} | 메세지={}", userId, e.getMessage(), e);
            return List.of();
        }
    }

    /**
     * AI 분석 장애 시 가용성 확보를 위한 폴백 로직
     */
    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            return geminiClient.analyzeShoppingQuery(query);
        } catch (Exception e) {
            log.warn("⚠️ [AI 의도분석 실패] 기본 폴백 모드 사용 | query='{}' | 사유={}", query, e.getMessage());
            // 기본값으로 수동 구성 (Keywords, Sort, minPrice, maxPrice, pageSize)
            return new SearchIntent(List.of(query), "VOLUME_DESC", null, null, 20);
        }
    }

    /**
     * 🛠️ [실무 핵심] 사용자 요청값과 AI 분석값의 전략적 병합
     * 우선순위: 사용자의 명시적 요청(Request) > AI의 추측(Intent)
     */
    private SearchIntent mergeRequestWithIntent(SearchIntent aiIntent, ProductSearchRequest request) {
        return new SearchIntent(
                aiIntent.keywords(),
                aiIntent.sort(),
                aiIntent.minPrice(),
                aiIntent.maxPrice(),
                request.pageSize() != null ? request.pageSize() : aiIntent.pageSize()
        );
    }

    private void logSampleData(UUID userId, List<ProductResponse> results) {
        if (CollectionUtils.isEmpty(results)) return;
        try {
            String sample = objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(results.get(0));
            log.debug("📦 [검색 결과 샘플] userId={} | 상위 1건:\n{}", userId, sample);
        } catch (Exception ignored) {}
    }
}