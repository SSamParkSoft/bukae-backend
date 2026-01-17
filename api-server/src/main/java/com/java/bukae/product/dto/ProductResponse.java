package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonSubTypes;
import com.fasterxml.jackson.annotation.JsonTypeInfo;
import com.java.bukae.product.dto.aliexpress.AliExpressProductResponse;
import com.java.bukae.product.dto.coupang.CoupangProductResponse;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Getter;

/**
 * <h2>[통합 상품 검색 응답 규격]</h2>
 * <p>
 * 이 클래스는 모든 쇼핑몰 응답 객체의 상위 추상 클래스입니다.<br>
 * 공통적으로 존재하는 필드(`productId`, `title`, `salePrice` 등)를 정의하며,<br>
 * 쇼핑몰별 특화 필드는 하위 클래스에서 확장합니다.
 * </p>
 *
 * <p>
 * <b>JSON 직렬화 시:</b> `mallType` 필드를 기준으로 구체적인 타입 정보가 포함됩니다.<br>
 * 예: `{"mallType": "ALI_EXPRESS", "commissionRate": "3.5%", ...}`
 * </p>
 */
@Getter
@JsonTypeInfo(use = JsonTypeInfo.Id.NAME, include = JsonTypeInfo.As.EXISTING_PROPERTY, property = "mallType", visible = true)
@JsonSubTypes({
                @JsonSubTypes.Type(value = AliExpressProductResponse.class, name = "ALI_EXPRESS"),
                @JsonSubTypes.Type(value = CoupangProductResponse.class, name = "COUPANG")
})
@Schema(description = "상품 공통 응답 정보", discriminatorProperty = "mallType")
public abstract class ProductResponse {

        @Schema(description = "쇼핑몰 자체 상품 식별 코드 (Internal ID)", example = "100500612345")
        protected final String productId;

        @Schema(description = "상품명. 사용자 검색 의도에 맞게 최적화된 명칭", example = "가성비 캠핑 의자")
        protected final String title;

        @Schema(description = "최종 판매가. 사용자가 실제로 결제하게 될 실구매가", example = "35000")
        protected final Long salePrice;

        @Schema(description = "통화 단위 (ISO 4217)", example = "KRW", defaultValue = "KRW")
        protected final String currency;

        @Schema(description = "대표 이미지 URL", example = "https://img.ali.com/product/123.jpg")
        protected final String thumbnailUrl;

        @Schema(description = "데이터 출처 쇼핑몰 명칭", example = "ALI_EXPRESS")
        protected final String mallName;

        @Schema(description = "쇼핑몰 타입 Enum 문자열 (ALI_EXPRESS | COUPANG)", example = "ALI_EXPRESS")
        protected final String mallType;

        protected ProductResponse(String productId, String title, Long salePrice, String currency, String thumbnailUrl,
                        String mallName, String mallType) {
                this.productId = productId;
                this.title = title;
                this.salePrice = salePrice;
                this.currency = currency;
                this.thumbnailUrl = thumbnailUrl;
                this.mallName = mallName;
                this.mallType = mallType;
        }

        public String productId() {
                return productId;
        }

        public String title() {
                return title;
        }

        public Long salePrice() {
                return salePrice;
        }
}