package com.java.bukae.product.adapter.aliexpress;

import com.java.bukae.product.dto.aliexpress.AliExpressProductResponse;
import com.java.bukae.product.dto.aliexpress.AliSearchRawItem;
import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.product.entity.MallType;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * <h2>알리익스프레스 상품 매퍼 (AliExpress Product Mapper)</h2>
 * <p>
 * 외부 API(AliExpress)로부터 받은 원시 데이터({@link AliSearchRawItem})를
 * 서비스 표준 응답 객체({@link ProductResponse})로 변환하는 책임을 담당합니다.
 * </p>
 * 
 * <h3>주요 책임</h3>
 * <ul>
 * <li>데이터 파싱 (String -> Long/Double/Integer 변환)</li>
 * <li>필드 매핑 및 포맷팅 (이미지 URL, 카테고리 경로 등)</li>
 * </ul>
 */
@Component
public class AliExpressProductMapper {

    private static final String MALL_NAME = "AliExpress";
    // 원본 코드의 RATING_FACTOR (20.0)을 유지
    private static final double RATING_FACTOR = 20.0;

    /**
     * 원시 응답 아이템을 도메인 표준 응답으로 변환합니다.
     *
     * @param item 알리익스프레스 Raw Data Item
     * @return 변환된 ProductResponse
     */
    public ProductResponse toResponse(AliSearchRawItem item) {
        // 이미지 리스트 추출
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty()) {
            images = List.of(item.getProductMainImageUrl());
        }

        // 카테고리 경로 포맷팅
        String categoryPath = String.format("%s > %s", item.getCategoryName1(), item.getCategoryName2());

        return AliExpressProductResponse.builder()
                .productId(String.valueOf(item.getProductId()))
                .title(item.getProductTitle())
                .originalPrice(parsePrice(item.getOriginalPrice()))
                .salePrice(parsePrice(item.getSalePrice()))
                .currency(item.getCurrency() != null ? item.getCurrency() : "KRW")
                .discountRate(item.getDiscount())
                .thumbnailUrl(item.getProductMainImageUrl())
                .imageUrls(images)
                .promotionUrl(item.getPromotionLink())
                .detailUrl(item.getProductDetailUrl())
                // .mallName(MALL_NAME) -> 원본 주석과 동일하게 처리 (Builder에서 String 사용)
                .mallName(MALL_NAME)
                .mallType(MallType.ALI_EXPRESS.name())
                .shopName(item.getShopName())
                .shopUrl(item.getShopUrl())
                .categoryPath(categoryPath)
                .rating(parseRating(item.getEvaluateRate()))
                .salesVolume(parseInteger(item.getLastestVolume()))
                .commissionRate(item.getCommissionRate())
                .build();
    }

    /**
     * 문자열 가격 정보를 Long 타입으로 안전하게 변환합니다.
     */
    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    /**
     * 백분율 형식의 평점 문자열을 5.0 만점 기준으로 변환합니다.
     * 예: "80%" -> 4.0
     */
    private Double parseRating(String r) {
        try {
            if (r == null)
                return 0.0;
            double percent = Double.parseDouble(r.replace("%", ""));
            return Math.round((percent / RATING_FACTOR) * 10.0) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    /**
     * 판매량 문자열에서 숫자만 추출하여 파싱합니다.
     */
    private Integer parseInteger(String s) {
        try {
            if (s == null)
                return 0;
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }
}
