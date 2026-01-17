package com.java.bukae.product.adapter.coupang;

import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import com.java.bukae.product.dto.coupang.CoupangSearchRawResponse;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.entity.MallType;
import org.springframework.stereotype.Component;

/**
 * <h2>쿠팡 상품 매퍼 (Coupang Product Mapper)</h2>
 * <p>
 * 쿠팡 API 응답
 * 객체({@link com.java.bukae.product.dto.CoupangSearchRawResponse.ProductItem})를
 * 서비스 표준 {@link ProductResponse}로 변환합니다.
 * </p>
 */
@Component
public class CoupangProductMapper {

    /**
     * 쿠팡 전용 원시 응답을 서비스 표준 응답으로 변환합니다.
     *
     * @param item 쿠팡 상품 정보
     * @return 변환된 상품 객체
     */
    public ProductResponse toResponse(CoupangSearchRawResponse.ProductItem item) {
        return CoupangProductResponse.builder()
                .productId(String.valueOf(item.getProductId()))
                .title(item.getProductName())
                .salePrice(item.getProductPrice())
                .currency("KRW")
                .thumbnailUrl(item.getProductImage())
                .mallName(MallType.COUPANG.name())
                .mallType(MallType.COUPANG.name())
                .productUrl(item.getProductUrl())
                .build();
    }
}
