package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.infrastructure.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;

/**
 * <h2>AliExpress 글로벌 데이터 어댑터 (Search Optimized)</h2>
 * <p>
 * 알리익스프레스 외부 API 규격을 서비스 표준 규격인 {@link ProductResponse}로 정규화하여 매핑합니다.
 * </p>
 *
 * <h3>업데이트 로그:</h3>
 * <ul>
 * <li><b>Strategy Fix:</b> 키워드 병합 검색(AND) 시 결과 0건 발생 위험을 제거하기 위해 Gemini 가 추출한
 * 영문 우선 키워드(Index 0) 단일 검색 전략으로 전환.</li>
 * <li><b>Resilience:</b> 5단계 Deep JSON 계층 구조 순회 로직 내재화 (NPE 방어).</li>
 * <li><b>Precision:</b> 원화(KRW) 정수 변환 및 별점 5.0 만점 기준 정규화 적용.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    /**
     * 사용자의 검색 의도를 바탕으로 알리익스프레스 상품 정보를 최적화하여 조회합니다.
     *
     * @param intent         Gemini AI가 분석한 구조화된 검색 의도 (인덱스 0번은 반드시 영문 핵심 명사)
     * @param userTrackingId 요청 사용자의 고유 제휴 식별자 (수익 링크 생성용)
     * @return 정규화된 상품 응답 리스트
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // ⭐️ [고도화 전략] 키워드를 합쳐서 보내면 AND 조건으로 인해 검색량이 급감함.
        // 인덱스 0번에 배치된 영문 핵심 키워드(Global Indexing 지원)만 추출하여 검색량(Recall)을 확보합니다.
        String primaryKeyword = (CollectionUtils.isEmpty(intent.keywords()))
                ? ""
                : intent.keywords().get(0);

        if (primaryKeyword.isBlank()) {
            log.warn("⚠️ [AliExpress Adapter] 추출된 검색 키워드가 없어 검색을 중단합니다.");
            return Collections.emptyList();
        }

        log.info("🔎 [AliExpress Adapter] 최적화 검색 실행 | Primary Keyword: [{}] | Max Price: [{}]",
                primaryKeyword, intent.maxPrice());

        int limit = (intent.pageSize() != null) ? intent.pageSize() : 20;

        // 1. 인프라 클라이언트를 통한 외부 API 통신 (HmacSHA256 서명 처리 포함)
        AliSearchRawResponse rawResponse = aliExpressClient.fetchFromAliApi(
                primaryKeyword,
                intent.maxPrice(),
                userTrackingId,
                limit
        );

        // 2. 데이터 추출 및 계층 편평화 (NPE 방어)
        List<AliSearchRawItem> rawItems = rawResponse.getProducts();

        if (CollectionUtils.isEmpty(rawItems)) {
            log.warn("📦 [AliExpress Adapter] 검색 결과가 존재하지 않습니다. (Query: {})", primaryKeyword);
            return Collections.emptyList();
        }

        log.info("✅ [AliExpress Adapter] 데이터 파싱 성공 | 수신 상품: {}건", rawItems.size());

        // 3. 도메인 모델(ProductResponse)로의 정규화 매핑
        return rawItems.stream()
                .map(this::mapToProductResponse)
                .toList();
    }

    /**
     * 알리익스프레스 로우 아이템을 서비스 표준 규격으로 변환합니다.
     * <p>수익 링크(Promotion Link) 및 평점 정규화가 이 단계에서 수행됩니다.</p>
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        return new ProductResponse(
                String.valueOf(item.getProductId()),   // JS 숫자 정밀도 이슈 방지를 위해 String 변환
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                "KRW",
                item.getProductMainImageUrl(),
                item.getPromotionLink(),               // 사용자의 Tracking ID 가 심겨진 최종 수익 링크
                "AliExpress",
                parseRating(item.getEvaluateRate())    // % 단위를 5.0 만점 별점으로 변환
        );
    }

    /**
     * 소수점이 포함된 문자열 가격을 원화 기준 Long 으로 안전하게 변환합니다.
     * @return 파싱 실패 시 0L 반환
     */
    private Long parsePrice(String priceStr) {
        try {
            if (priceStr == null || priceStr.isBlank()) return 0L;
            return Double.valueOf(priceStr).longValue();
        } catch (NumberFormatException e) {
            log.error("❌ [AliExpress Adapter] 가격 파싱 오류: {}", priceStr);
            return 0L;
        }
    }

    /**
     * "92.1%" 형태의 백분율 평점을 5.0 만점 기준 실수로 정규화합니다.
     * <p>계산식: (Percentage / 20.0)</p>
     */
    private Double parseRating(String rateStr) {
        try {
            if (rateStr == null || rateStr.isBlank()) return 0.0;
            String cleanRate = rateStr.replace("%", "").trim();
            double percentage = Double.parseDouble(cleanRate);
            return Math.round((percentage / 20.0) * 10) / 10.0; // 소수점 첫째자리 반올림
        } catch (Exception e) {
            return 0.0;
        }
    }

    @Override
    public List<ProductResponse> fetchTrending() {
        return Collections.emptyList();
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}