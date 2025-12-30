package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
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
        // 1. 키워드 검증
        String combinedKeyword = intent.getCombinedKeywords();
        if (!StringUtils.hasText(combinedKeyword)) {
            log.warn("⚠️ [Coupang Adapter] 검색 키워드가 비어 있어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. API 호출 (쿠팡 파트너스 API는 limit 최대 10건)
            CoupangSearchRawResponse raw = coupangClient.search(combinedKeyword, intent.pageSize(), userTrackingId);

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
         * 이는 Swagger 명세 및 프론트엔드의 MallType 분기 로직과 100% 일치하게 됩니다.
         */
        return new ProductResponse(
                String.valueOf(item.getProductId()),
                item.getProductName(),
                null,                  // 쿠팡은 할인 전 원가를 제공하지 않음
                item.getProductPrice(),   // 최종 판매가
                "KRW",                 // 쿠팡 파트너스는 국내 고정
                null,                  // 할인율 정보 없음
                item.getProductImage(),
                List.of(item.getProductImage()),
                item.getProductUrl(),     // 수익 링크 (DeepLink)
                item.getProductUrl(),     // 상세 페이지 원본
                MallType.COUPANG.name(),  // ✨ Enum 기반으로 오타 방지 및 일관성 확보
                null,                     // 상점명 미제공
                null,                     // 상점 URL 미제공
                null,                     // 카테고리 경로 미제공
                null,                     // 평점 데이터 확인 필요 시 추가 매핑
                null,                     // 판매량 미제공
                null                      // 수수료율 미제공 (필요 시 계산 로직 추가)
        );
    }

    @Override
    public MallType getMallType() {
        return MallType.COUPANG;
    }
}