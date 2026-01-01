package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.CoupangProductResponse; // Added explicit import though in same package? No, need to be safe.
import com.java.bukae.product.dto.SearchIntent;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.external.coupang.CoupangClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;

/**
 * <h2>Coupang Adapter</h2>
 * <p>
 * 쿠팡 파트너스 API 응답을 서비스 표준 ProductResponse로 변환합니다.
 * MallType Enum을 직접 사용하여 응답 데이터의 일관성을 확보합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoupangAdapter implements ShoppingAdapter {

    private final CoupangClient coupangClient;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 키워드 검증 (한국어 최적 키워드 우선 사용)
        String searchKeyword = StringUtils.hasText(intent.koreanKeyword())
                ? intent.koreanKeyword()
                : intent.getCombinedKeywords();

        if (!StringUtils.hasText(searchKeyword)) {
            log.warn("⚠️ [Coupang Adapter] 검색 키워드가 비어 있어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. API 호출 (쿠팡 파트너스 API는 limit 최대 10건)
            CoupangSearchRawResponse raw = coupangClient.search(searchKeyword, intent.pageSize(), userTrackingId);

            // 3. 도메인 공통 규격으로 매핑
            return raw.getProductList().stream()
                    .map(this::mapToProductResponse)
                    .toList();

        } catch (Exception e) {
            // 운영 포인트: 특정 몰의 장애가 전체 통합 검색 결과를 오염시키지 않도록 예외 격리
            log.error("❌ [Coupang Adapter] 검색 프로세스 장애 | 의도: {} | 사유: {}", intent, e.getMessage());
            return Collections.emptyList();
        }
    }

    /**
     * 쿠팡 전용 응답 객체를 통합 DTO로 변환
     */
    private ProductResponse mapToProductResponse(CoupangSearchRawResponse.ProductItem item) {
        /*
         * [실무 가이드]
         * mallName에 MallType.COUPANG.name()을 사용함으로써 "COUPANG" 문자열을 확정합니다.
         * Builder 패턴을 사용하여 가독성을 높이고 필드 누락 실수를 방지합니다.
         */
        return CoupangProductResponse.builder()
                .productId(String.valueOf(item.getProductId()))
                .title(item.getProductName())
                .salePrice(item.getProductPrice())
                .currency("KRW")
                .thumbnailUrl(item.getProductImage())
                .mallName(MallType.COUPANG.name())
                .mallType(MallType.COUPANG.name())
                .productUrl(item.getProductUrl()) // Coupang specific
                .build();
    }

    @Override
    public MallType getMallType() {
        return MallType.COUPANG;
    }
}