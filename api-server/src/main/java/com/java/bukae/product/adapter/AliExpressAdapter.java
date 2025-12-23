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
 * <h2>알리익스프레스 데이터 어댑터 (글로벌 검색 최적화 버전)</h2>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // ⭐️ [고도화] 단일 키워드가 아닌, 리스트 내의 모든 키워드(영문+한글)를 합쳐서 검색 퀄리티 극대화
        // 예: ["Lightweight Chair", "경량 체어"] -> "Lightweight Chair 경량 체어"
        String combinedKeyword = CollectionUtils.isEmpty(intent.keywords())
                ? ""
                : String.join(" ", intent.keywords());

        log.info("🔎 [AliExpress Adapter] 검색 실행 | 최적화 쿼리: [{}] | 가격제한: [{}]", combinedKeyword, intent.maxPrice());

        // 1. 클라이언트 호출 (합쳐진 키워드 전달)
        AliSearchRawResponse raw = aliExpressClient.fetchFromAliApi(combinedKeyword, intent.maxPrice(), userTrackingId);

        // 2. 결과 검증
        if (raw == null || CollectionUtils.isEmpty(raw.getProducts())) {
            log.warn("📦 [AliExpress Adapter] 검색 결과가 0건입니다. (Query: {})", combinedKeyword);
            return Collections.emptyList();
        }

        // 3. 표준 규격(ProductResponse)으로 매핑
        return raw.getProducts().stream()
                .map(item -> new ProductResponse(
                        item.getProductId(),
                        item.getProductTitle(),
                        parsePrice(item.getOriginalPrice()),
                        parsePrice(item.getSalePrice()),
                        "KRW",
                        item.getProductMainImageUrl(),
                        item.getPromotionLink(),
                        "AliExpress",
                        parseRating(item.getEvaluateRate())
                )).toList();
    }

    /**
     * 알리의 소수점 문자열 가격을 Long 으로 안전하게 변환
     */
    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 알리의 "92.1%" 평점 데이터를 5.0 만점 기준으로 변환
     */
    private Double parseRating(String r) {
        try {
            if (r == null || r.isBlank()) return 0.0;
            String cleanRate = r.replace("%", "").trim();
            double percentage = Double.parseDouble(cleanRate);
            return Math.round((percentage / 20.0) * 10) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    @Override public List<ProductResponse> fetchTrending() { return Collections.emptyList(); }
    @Override public MallType getMallType() { return MallType.ALI_EXPRESS; }
}