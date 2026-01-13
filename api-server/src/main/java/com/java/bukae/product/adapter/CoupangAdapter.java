package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.dto.CoupangProductResponse;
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
 * <h2>쿠팡 어댑터 (Coupang Adapter)</h2>
 * <p>
 * 쿠팡 파트너스 API를 통해 상품 정보를 조회하고,
 * 서비스 표준 {@link ProductResponse} 객체로 변환하여 시스템에 통합합니다.
 * </p>
 *
 * <h3>주요 특징</h3>
 * <ul>
 * <li><b>HMAC 인증:</b> Client 모듈에 위임하여 복잡한 인증 로직을 처리합니다.</li>
 * <li><b>단일 키워드:</b> 쿠팡 API 특성상 다중 키워드 지원이 제한적이므로 한국어 중심의 최적화된 단일 키워드를
 * 사용합니다.</li>
 * <li><b>장애 격리:</b> 외부 연동 실패 시 안전하게 빈 목록을 반환합니다.</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class CoupangAdapter implements ShoppingAdapter {

    private final CoupangClient coupangClient;

    /**
     * 쿠팡 상품 검색을 수행합니다.
     *
     * @param intent         검색 의도 (한국어 키워드 우선 사용)
     * @param userTrackingId 쿠팡 파트너스 트래킹 ID (사용자별 수익화 태그)
     * @return 표준화된 상품 목록
     */
    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 키워드 검증 (한국어 최적 키워드 우선 사용)
        // 쿠팡 검색은 정확한 단일 명사 키워드가 가장 효과적입니다.
        String searchKeyword = StringUtils.hasText(intent.koreanKeyword())
                ? intent.koreanKeyword()
                : (intent.keywords() != null ? String.join(" ", intent.keywords()) : "");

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
     * 쿠팡 전용 원시 응답(ProductItem)을 서비스 표준 응답(ProductResponse)으로 변환합니다.
     *
     * @param item 쿠팡 상품 정보
     * @return 변환된 상품 객체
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