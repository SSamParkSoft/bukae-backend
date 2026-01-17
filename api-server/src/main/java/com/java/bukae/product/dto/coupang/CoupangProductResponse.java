package com.java.bukae.product.dto.coupang;

import com.java.bukae.product.dto.ProductResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

/**
 * <h2>쿠팡 전용 상품 응답</h2>
 * <p>
 * 쿠팡은 원가(Original Price)나 판매량 정보를 제공하지 않으므로,
 * 최소한의 필수 필드와 수익 링크(DeepLink) 위주로 구성됩니다.
 * </p>
 */
@Getter
@ToString(callSuper = true)
@Schema(description = "쿠팡 상품 상세 정보")
public class CoupangProductResponse extends ProductResponse {

    @Schema(description = "수익 링크 (DeepLink). 이 링크를 통해 구매가 발생해야 수익이 집계됨", example = "https://link.coupang.com/re/AFFSDP?...")
    private final String productUrl;

    @Builder
    public CoupangProductResponse(String productId, String title, Long salePrice, String currency,
            String thumbnailUrl, String mallName, String mallType,
            String productUrl) {
        super(productId, title, salePrice, currency, thumbnailUrl, mallName, mallType);
        this.productUrl = productUrl;
    }
}
