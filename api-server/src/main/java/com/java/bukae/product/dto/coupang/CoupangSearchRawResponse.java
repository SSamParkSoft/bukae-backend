package com.java.bukae.product.dto.coupang;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * [쿠팡 파트너스 API 최상위 응답 DTO]
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class CoupangSearchRawResponse {

    @JsonProperty("rCode")
    private String rCode; // 성공 시 "0"

    @JsonProperty("rMessage")
    private String rMessage;

    private CoupangData data;

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class CoupangData {
        private String landingUrl;
        private List<ProductItem> productData;
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class ProductItem {
        private Long productId;
        private String productName;
        private Long productPrice;
        private String productImage;
        private String productUrl;
        private String keyword;
        private Integer rank;
        private Boolean isRocket;
        private Boolean isFreeShipping;
    }

    /**
     * 안전한 상품 리스트 추출 (NPE 방어)
     */
    public List<ProductItem> getProductList() {
        if (data == null || data.getProductData() == null) {
            return Collections.emptyList();
        }
        return data.getProductData();
    }
}