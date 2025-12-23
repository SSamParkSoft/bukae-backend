package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Data;

/**
 * [AliExpress Search API 전용] 개별 상품 로우 데이터
 * aliexpress.affiliate.product.query 응답 전용입니다.
 */
@Data
public class AliSearchRawItem {
    @JsonProperty("product_id")
    private String productId;

    @JsonProperty("product_title")
    private String productTitle;

    @JsonProperty("product_main_image_url")
    private String productMainImageUrl;

    @JsonProperty("original_price")
    private String originalPrice;

    @JsonProperty("sale_price")
    private String salePrice;

    @JsonProperty("sale_price_currency")
    private String salePriceCurrency;

    @JsonProperty("target_sale_price")
    private String targetSalePrice;

    @JsonProperty("target_sale_price_currency")
    private String targetSalePriceCurrency;

    @JsonProperty("promotion_link")
    private String promotionLink;

    @JsonProperty("evaluate_rate")
    private String evaluateRate;

    @JsonProperty("lastest_volume")
    private String lastestVolume;

    @JsonProperty("shop_name")
    private String shopName;
}