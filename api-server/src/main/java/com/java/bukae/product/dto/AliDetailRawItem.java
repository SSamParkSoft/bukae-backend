package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.List;

/**
 * [AliDetailRawItem] - 상품 상세 데이터 필드 매핑
 */
@Getter @Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliDetailRawItem {
    @JsonProperty("product_id") private String productId;
    @JsonProperty("product_title") private String productTitle;
    @JsonProperty("product_main_image_url") private String productMainImageUrl;
    @JsonProperty("product_small_image_urls") private List<String> productSmallImageUrls;
    @JsonProperty("product_detail_url") private String productDetailUrl;
    @JsonProperty("sale_price") private String salePrice;
    @JsonProperty("original_price") private String originalPrice;
    @JsonProperty("evaluate_rate") private String evaluateRate;
    @JsonProperty("shop_name") private String shopName;
    @JsonProperty("shop_url") private String shopUrl;
    @JsonProperty("first_level_category_name") private String firstLevelCategoryName;
    @JsonProperty("discount") private String discount;
    @JsonProperty("lastest_volume") private String lastestVolume;
    @JsonProperty("promotion_link") private String promotionLink;
    @JsonProperty("promo_code_info") private AliPromoCode promoCodeInfo;

    @Getter @Setter
    public static class AliPromoCode {
        @JsonProperty("promo_code") private String promoCode;
        @JsonProperty("code_value") private String codeValue;
    }
}