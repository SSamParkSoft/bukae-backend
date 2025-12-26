package com.java.bukae.product.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * [AliDetailRawItem] - 알리익스프레스 상품 상세 데이터 개별 항목
 */
@Getter @Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliDetailRawItem {
    @JsonProperty("product_id") private String productId;
    @JsonProperty("product_title") private String productTitle;
    @JsonProperty("product_main_image_url") private String productMainImageUrl;

    // ⭐️ 중요: 알리 API는 이미지 리스트를 {"string": [...]} 객체로 감싸서 내려줌
    @JsonProperty("product_small_image_urls")
    private SmallImageWrapper smallImageWrapper;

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

    /**
     * 어댑터에서 편리하게 사용하기 위한 헬퍼 메서드
     */
    public List<String> getProductSmallImageUrls() {
        return (smallImageWrapper != null && smallImageWrapper.getStringList() != null)
                ? smallImageWrapper.getStringList() : Collections.emptyList();
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SmallImageWrapper {
        @JsonProperty("string") private List<String> stringList;
    }

    @Getter @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class AliPromoCode {
        @JsonProperty("promo_code") private String promoCode;
        @JsonProperty("code_value") private String codeValue;
    }
}