package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.AliSearchRawItem;
import com.java.bukae.product.dto.AliSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.infrastructure.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;

/**
 * <h2>알리익스프레스 데이터 어댑터</h2>
 * <p>
 * 외부 API 규격인 {@link AliSearchRawItem}을 우리 서비스의 표준 규격인 {@link ProductResponse}로 변환합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    /**
     * Gemini가 분석한 의도(Intent)를 바탕으로 알리익스프레스 상품 검색을 수행합니다.
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent) {
        // 1. 키워드 추출 (AI가 뽑아준 키워드가 없으면 빈 검색으로 처리)
        String mainKeyword = CollectionUtils.isEmpty(intent.keywords()) ? "" : intent.keywords().get(0);

        log.info("🔎 [AliExpress Adapter] 검색 시작: 키워드=[{}], 가격제한=[{}]", mainKeyword, intent.maxPrice());

        // 2. 클라이언트 호출 (메서드명 일치: fetchFromAliApi)
        AliSearchRawResponse rawResponse = aliExpressClient.fetchFromAliApi(mainKeyword, intent.maxPrice());

        // 3. 결과 검증 (NPE 및 빈 데이터 방어)
        if (rawResponse == null || CollectionUtils.isEmpty(rawResponse.getProducts())) {
            log.warn("📦 [AliExpress Adapter] 검색 결과가 비어 있습니다. (Keyword: {})", mainKeyword);
            return Collections.emptyList();
        }

        // 4. 표준 규격으로 변환 (Mapping)
        List<ProductResponse> standardResponses = rawResponse.getProducts().stream()
                .map(this::mapToProductResponse)
                .toList();

        log.info("✅ [AliExpress Adapter] 변환 완료: 총 [{}]건의 상품 반환", standardResponses.size());
        return standardResponses;
    }

    /**
     * 알리익스프레스 전용 로우 데이터를 표준 ProductResponse로 변환합니다.
     */
    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        return new ProductResponse(
                item.getProductId(),
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                "KRW",                                  // Client 에서 KRW 로 요청하므로 고정
                item.getProductMainImageUrl(),
                item.getPromotionLink(),                // 제휴 마케팅 수익 링크
                "AliExpress",
                parseRating(item.getEvaluateRate())     // 평점 정규화
        );
    }

    /**
     * 문자열 가격 데이터를 안전하게 Long 으로 변환합니다.
     * 알리 API는 소수점 포함 문자열(예: "15.90")로 보낼 수 있어 Double 파싱 후 변환이 필수입니다.
     */
    private Long parsePrice(String priceStr) {
        try {
            if (priceStr == null || priceStr.isBlank()) return 0L;
            return Double.valueOf(priceStr).longValue();
        } catch (NumberFormatException e) {
            log.error("❌ [AliExpress Adapter] 가격 파싱 실패: [{}]", priceStr);
            return 0L;
        }
    }

    /**
     * "92.1%"와 같은 백분율 문자열을 5.0 만점 기준의 숫자로 정규화합니다.
     */
    private Double parseRating(String rateStr) {
        try {
            if (rateStr == null || rateStr.isBlank()) return 0.0;
            // "%" 제거 후 5점 만점으로 환산 (100% -> 5.0)
            String cleanRate = rateStr.replace("%", "").trim();
            double percentage = Double.parseDouble(cleanRate);
            return Math.round((percentage / 20.0) * 10) / 10.0; // 소수점 첫째자리 반올림
        } catch (Exception e) {
            log.error("❌ [AliExpress Adapter] 평점 파싱 실패: [{}]", rateStr);
            return 0.0;
        }
    }

    @Override
    public List<ProductResponse> fetchTrending() {
        // 필요 시 AliExpressClient의 fetchTrendingProducts() 호출 로직 구현
        return Collections.emptyList();
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}