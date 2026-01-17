package com.java.bukae.product.dto.aliexpress;

import com.java.bukae.product.dto.ProductResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Getter;
import lombok.ToString;

import java.util.List;

/**
 * <h2>알리익스프레스 전용 상품 응답</h2>
 * <p>
 * 알리익스프레스 특화 필드(원가, 판매량, 수수료율 등)를 포함합니다.
 * </p>
 */
@Getter
@ToString(callSuper = true)
@Schema(description = "알리익스프레스 상품 상세 정보")
public class AliExpressProductResponse extends ProductResponse {

    @Schema(description = "할인 전 원가. UI 취소선 표시용", example = "50000")
    private final Long originalPrice;

    @Schema(description = "할인율 문자열", example = "30%")
    private final String discountRate;

    @Schema(description = "상세 이미지 리스트 (5~10장)", example = "[\"https://img.com/1.jpg\"]")
    private final List<String> imageUrls;

    @Schema(description = "제휴(Affiliate) 링크", example = "https://s.click.aliexpress.com/e/_Dd...")
    private final String promotionUrl;

    @Schema(description = "상세 페이지 원본 URL", example = "https://www.aliexpress.com/item/123.html")
    private final String detailUrl;

    @Schema(description = "상점명", example = "Nike Official Store")
    private final String shopName;

    @Schema(description = "상점 URL", example = "https://naturehike.aliexpress.com")
    private final String shopUrl;

    @Schema(description = "카테고리 경로", example = "스포츠/레저 > 캠핑 > 의자")
    private final String categoryPath;

    @Schema(description = "사용자 평점 (5.0 만점)", example = "4.8")
    private final Double rating;

    @Schema(description = "최근 판매량", example = "1500")
    private final Integer salesVolume;

    @Schema(description = "수수료율 (수익성 지표)", example = "3.5%")
    private final String commissionRate;

    @Builder
    public AliExpressProductResponse(String productId, String title, Long salePrice, String currency,
            String thumbnailUrl, String mallName, String mallType,
            Long originalPrice, String discountRate, List<String> imageUrls, String promotionUrl, String detailUrl,
            String shopName, String shopUrl, String categoryPath, Double rating, Integer salesVolume,
            String commissionRate) {
        super(productId, title, salePrice, currency, thumbnailUrl, mallName, mallType);
        this.originalPrice = originalPrice;
        this.discountRate = discountRate;
        this.imageUrls = imageUrls;
        this.promotionUrl = promotionUrl;
        this.detailUrl = detailUrl;
        this.shopName = shopName;
        this.shopUrl = shopUrl;
        this.categoryPath = categoryPath;
        this.rating = rating;
        this.salesVolume = salesVolume;
        this.commissionRate = commissionRate;
    }
}
