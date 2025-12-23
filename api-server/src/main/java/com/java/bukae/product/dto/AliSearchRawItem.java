package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

@Getter @Setter
public class AliSearchRawItem {
    @JsonProperty("product_id")
    private Long productId;

    @JsonProperty("product_title")
    private String productTitle;

    @JsonProperty("product_main_image_url")
    private String productMainImageUrl;

    @JsonProperty("original_price")
    private String originalPrice;

    @JsonProperty("sale_price")
    private String salePrice;

    @JsonProperty("promotion_link")
    private String promotionLink;

    @JsonProperty("evaluate_rate")
    private String evaluateRate; // "80.0%" 형태로 오므로 String 유지
}