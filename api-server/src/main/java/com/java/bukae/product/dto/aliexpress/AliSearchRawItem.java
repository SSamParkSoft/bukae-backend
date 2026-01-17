package com.java.bukae.product.dto.aliexpress;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.Getter;
import lombok.Setter;

import java.util.Collections;
import java.util.List;

/**
 * <h2>알리익스프레스 상품 원시 데이터 (DTO)</h2>
 * <p>
 * AliExpress API(Affiliate API)의 응답 JSON을 매핑하는 Data Transfer Object입니다.<br>
 * 응답 필드명이 snake_case로 되어 있어 {@link JsonProperty}를 통해 매핑합니다.<br>
 * 일부 필드(예: 이미지 리스트)는 중첩된 JSON 구조를 가지므로 별도 Wrapper 클래스를 사용합니다.
 * </p>
 */
@Getter
@Setter
@JsonIgnoreProperties(ignoreUnknown = true)
public class AliSearchRawItem {
    @JsonProperty("product_id")
    private Long productId;
    @JsonProperty("product_title")
    private String productTitle;
    @JsonProperty("product_main_image_url")
    private String productMainImageUrl;
    @JsonProperty("product_detail_url")
    private String productDetailUrl;
    @JsonProperty("promotion_link")
    private String promotionLink;

    // 상세 이미지 래퍼 (알리 특유의 {"string": []} 구조 대응)
    @JsonProperty("product_small_image_urls")
    private SmallImageWrapper smallImageWrapper;

    // 가격 정보 (KRW 기준 필드 우선 매핑)
    @JsonProperty("target_sale_price")
    private String salePrice;
    @JsonProperty("target_original_price")
    private String originalPrice;
    @JsonProperty("target_sale_price_currency")
    private String currency;

    // 지표 및 할인
    @JsonProperty("discount")
    private String discount;
    @JsonProperty("evaluate_rate")
    private String evaluateRate;
    @JsonProperty("lastest_volume")
    private String lastestVolume;
    @JsonProperty("commission_rate")
    private String commissionRate;

    // 카테고리 정보
    @JsonProperty("first_level_category_id")
    private Long firstLevelCategoryId;
    @JsonProperty("second_level_category_id")
    private Long secondLevelCategoryId;
    @JsonProperty("first_level_category_name")
    private String categoryName1;
    @JsonProperty("second_level_category_name")
    private String categoryName2;

    // 상점 정보
    @JsonProperty("shop_name")
    private String shopName;
    @JsonProperty("shop_url")
    private String shopUrl;

    /**
     * 편의 메서드: 상세 이미지 리스트를 안전하게 추출
     */
    public List<String> getSmallImageUrls() {
        return (smallImageWrapper != null && smallImageWrapper.getStringList() != null)
                ? smallImageWrapper.getStringList()
                : Collections.emptyList();
    }

    @Getter
    @Setter
    @JsonIgnoreProperties(ignoreUnknown = true)
    public static class SmallImageWrapper {
        @JsonProperty("string")
        private List<String> stringList;
    }
}