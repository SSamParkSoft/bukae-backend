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
 *
 * <p>
 * 외부 요청(API Controller)과 실제 쇼핑몰 검색 로직 사이의
 * <b>비즈니스 오케스트레이션 계층</b>입니다.
 * </p>
 *
 * <h3>책임 범위</h3>
 * <ul>
 *   <li>사용자 검색어에 대한 AI 의도 분석</li>
 *   <li>검색 대상 쇼핑몰 결정</li>
 *   <li>쇼핑몰 어댑터 선택 및 위임</li>
 *   <li>운영 관점의 로깅 및 장애 폴백 처리</li>
 * </ul>
 *
 * <p>
 * ⚠️ 본 클래스는 "비즈니스 흐름 조율"만 담당하며,
 * 실제 외부 API 통신, 데이터 변환 로직은 각 Adapter에 위임합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ProductSearchFacade {

    /** LLM 기반 검색 의도 분석 클라이언트 (Gemini) */
    private final GeminiClient geminiClient;

    /** 쇼핑몰 타입에 따라 적절한 Adapter를 반환하는 레지스트리 */
    private final ShoppingAdapterRegistry adapterRegistry;

    /** 운영 로그(JSON 샘플 출력 등) 용도 */
    private final ObjectMapper objectMapper;

    /**
     * <h2>상품 검색 통합 진입점 (동기 처리)</h2>
     *
     * <p>
     * 본 메서드는 <b>동기 방식</b>으로 동작합니다.
     * 초기 스타트업 단계에서:
     * <ul>
     *   <li>트래픽 규모가 크지 않고</li>
     *   <li>외부 API 호출 비용(IO)이 주 비용이며</li>
     *   <li>즉시 결과 반환 UX가 중요한 상황</li>
     * </ul>
     * 에 최적화된 구조입니다.
     * </p>
     *
     * <p>
     * 추후 쇼핑몰 수 증가 / 응답 지연 / 스트리밍 요구가 발생하면
     * 내부 병렬 처리 또는 MQ/SSE 구조로 자연스럽게 확장 가능합니다.
     * </p>
     *
     * @param request 사용자 검색 요청 DTO
     * @param userId  내부 로깅 및 추적을 위한 사용자 UUID
     * @return 검색된 상품 리스트
     */
    public List<ProductResponse> search(ProductSearchRequest request, UUID userId) {
        final long startTime = System.currentTimeMillis();

        /*
         * 1️⃣ AI 기반 검색 의도 분석
         *
         * - Gemini 장애 시 전체 검색이 실패하지 않도록
         *   반드시 fallback 전략을 적용
         */
        SearchIntent intent = analyzeIntentWithFallback(request.query());

        /*
         * 2️⃣ 검색 대상 쇼핑몰 결정
         *
         * - 명시되지 않은 경우 기본값은 ALI_EXPRESS
         * - 향후 프론트 또는 AI가 동적으로 몰을 지정해도 구조 변경 없음
         */
        MallType targetMall = (request.targetMall() != null)
                ? request.targetMall()
                : MallType.ALI_EXPRESS;

        /*
         * 3️⃣ 최종 검색 의도 확정
         *
         * - AI 결과 + 시스템 정책(몰 지정)을 결합
         * - Adapter 계층에는 "확정된 의도"만 전달
         */
        SearchIntent finalIntent = new SearchIntent(
                intent.keywords(),
                targetMall.name(),
                intent.category(),
                intent.maxPrice(),
                intent.pageSize()
        );

        log.info(
                "🧠 [AI 분석 완료] userId={} | keywords={} | targetMall={}",
                userId,
                finalIntent.keywords(),
                targetMall
        );

        /*
         * 4️⃣ 쇼핑몰 어댑터를 통한 실제 검색 수행
         *
         * - userTrackingId: 외부 제휴 API 전달용 (String 그대로 유지)
         * - userId: 내부 로깅 / 추적 / 감사 목적
         */
        List<ProductResponse> results = adapterRegistry
                .getAdapter(targetMall)
                .search(finalIntent, request.userTrackingId());

        /*
         * 5️⃣ 운영 디버깅용 샘플 데이터 로깅
         *
         * - 전체 결과 로깅은 절대 금지
         * - 첫 번째 결과 1건만 JSON Pretty Print
         */
        logSampleData(results);

        log.info(
                "✅ [검색 완료] userId={} | elapsed={}ms | resultCount={}",
                userId,
                System.currentTimeMillis() - startTime,
                results.size()
        );

        return results;
    }

    /**
     * AI 의도 분석 + 장애 대비 폴백 처리
     *
     * <p>
     * AI 서비스 장애는 "검색 불가" 사유가 되지 않도록 설계합니다.
     * </p>
     */
    private SearchIntent analyzeIntentWithFallback(String query) {
        try {
            return geminiClient.analyzeShoppingQuery(query);
        } catch (Exception e) {
            log.warn(
                    "⚠️ [AI 장애] Gemini 분석 실패 → 폴백 모드 전환 | query={} | reason={}",
                    query,
                    e.getMessage()
            );

            // 폴백 전략:
            // - 사용자 입력을 그대로 키워드로 사용
            // - 카테고리 ETC
            // - 기본 페이지 사이즈 적용
            return new SearchIntent(
                    List.of(query),
                    null,
                    "ETC",
                    null,
                    20
            );
        }
    }

    /**
     * 운영 환경에서 구조 확인용 샘플 로그 출력
     */
    private void logSampleData(List<ProductResponse> results) {
        if (CollectionUtils.isEmpty(results)) {
            return;
        }

        try {
            String sampleJson = objectMapper
                    .writerWithDefaultPrettyPrinter()
                    .writeValueAsString(results.get(0));

            log.info("📦 [검색 결과 샘플 1건]\n{}", sampleJson);
        } catch (Exception ignored) {
            // 로그 출력 실패는 비즈니스 흐름에 영향 주지 않음
        }
    }
}
