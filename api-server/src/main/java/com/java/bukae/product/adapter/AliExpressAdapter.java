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
 * <h2>AliExpress 글로벌 데이터 어댑터 (English-First Strategy)</h2>
 * <p>
 * 알리익스프레스 제휴 API의 특성상 영문 검색 시 가장 정확한 결과가 반환되므로,
 * Gemini 가 추출한 영문 키워드를 사용하여 검색을 수행합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    /**
     * 영문 키워드를 활용하여 글로벌 검색 재현율(Recall)을 극대화합니다.
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // ⭐️ [전략 변경] 리스트의 0번째 요소(Gemini 가 생성한 고품질 영문 키워드)를 검색어로 사용
        String searchKeyword = CollectionUtils.isEmpty(intent.keywords())
                ? ""
                : intent.keywords().get(0);

        if (searchKeyword.isBlank()) {
            log.warn("⚠️ [알리 어댑터] 검색 키워드가 유효하지 않아 요청을 중단합니다.");
            return Collections.emptyList();
        }

        log.info("🔎 [알리 어댑터] 글로벌 검색 실행 | 영문 키워드: [{}] | 한글(참조): [{}]",
                searchKeyword, intent.keywords().size() > 1 ? intent.keywords().get(1) : "N/A");

        int limit = (intent.pageSize() != null) ? intent.pageSize() : 20;

        // 1. 인프라 클라이언트를 통한 글로벌 서버 통신
        AliSearchRawResponse rawResponse = aliExpressClient.fetchFromAliApi(
                searchKeyword,
                intent.maxPrice(),
                userTrackingId,
                limit
        );

        // 2. 데이터 계층 편평화 및 유효성 검사
        List<AliSearchRawItem> rawItems = rawResponse.getProducts();

        if (CollectionUtils.isEmpty(rawItems)) {
            log.warn("📦 [알리 어댑터] 검색 결과가 존재하지 않습니다 (Keyword: {})", searchKeyword);
            return Collections.emptyList();
        }

        log.info("✅ [알리 어댑터] 데이터 수신 성공 | 수신 상품: {}건", rawItems.size());

        // 3. 도메인 모델(ProductResponse)로의 정규화 매핑
        return rawItems.stream()
                .map(this::mapToProductResponse)
                .toList();
    }

    /**
     * 알리익스프레스 데이터를 서비스 표준 응답 규격으로 변환합니다.
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        return new ProductResponse(
                String.valueOf(item.getProductId()),   // JS 정밀도 이슈 방지를 위한 String 변환
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                "KRW",
                item.getProductMainImageUrl(),
                item.getPromotionLink(),               // 개인 제휴 수익 링크
                "AliExpress",
                parseRating(item.getEvaluateRate())    // 별점 5.0 만점 정규화
        );
    }

    /**
     * 알리 특유의 소수점 포함 문자열 가격("15.90")을 원화 단위 Long 으로 변환합니다.
     */
    private Long parsePrice(String priceStr) {
        try {
            if (priceStr == null || priceStr.isBlank()) return 0L;
            return Double.valueOf(priceStr).longValue();
        } catch (NumberFormatException e) {
            log.error("❌ [알리 어댑터] 가격 파싱 실패: {}", priceStr);
            return 0L;
        }
    }

    /**
     * "%" 단위의 문자열 평점을 5.0 만점 기준으로 변환합니다.
     */
    private Double parseRating(String rateStr) {
        try {
            if (rateStr == null || rateStr.isBlank()) return 0.0;
            String cleanRate = rateStr.replace("%", "").trim();
            double percentage = Double.parseDouble(cleanRate);
            // 100점 -> 5.0점 (나누기 20)
            return Math.round((percentage / 20.0) * 10) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    @Override public List<ProductResponse> fetchTrending() { return Collections.emptyList(); }
    @Override public MallType getMallType() { return MallType.ALI_EXPRESS; }
}