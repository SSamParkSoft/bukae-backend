package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.external.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

/**
 * <h2>AliExpress Adapter</h2>
 * 도메인 계층의 검색 의도(SearchIntent)를 외부 인프라 서비스로 중계합니다.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;
    private static final String MALL_NAME = "AliExpress";
    private static final double RATING_FACTOR = 20.0;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        // 1. 검색 키워드 유효성 검사 (다중 키워드 전략 지원)
        boolean hasEnglishKeyword = intent.englishKeyword() != null && !intent.englishKeyword().isBlank();
        boolean hasLegacyKeywords = !CollectionUtils.isEmpty(intent.keywords());

        if (!hasEnglishKeyword && !hasLegacyKeywords) {
            log.warn("⚠️ [AliExpress Adapter] 검색 키워드가 없어 빈 결과를 반환합니다.");
            return Collections.emptyList();
        }

        try {
            // 2. 외부 API 호출 (Intent 객체를 통째로 전달하여 호환성 해결)
            AliSearchRawResponse raw = aliExpressClient.fetchFromAliApi(intent, userTrackingId);

            if (raw == null || raw.getProducts() == null) {
                return Collections.emptyList();
            }

            // 3. 도메인 공통 응답 객체로 변환
            return raw.getProducts()
                    .stream()
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());

        } catch (Exception e) {
            // 외부 몰 장애가 다른 몰 검색에 영향을 주지 않도록 예외 격리
            log.error("❌ [AliExpress Adapter] 검색 프로세스 장애 | 의도: {} | 사유: {}", intent, e.getMessage());
            return Collections.emptyList();
        }
    }

    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty())
            images = List.of(item.getProductMainImageUrl());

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
                .promotionUrl(item.getPromotionLink()) // Ali specific field
                .detailUrl(item.getProductDetailUrl())
                // .mallName(MALL_NAME)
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

    private Long parsePrice(String p) {
        try {
            return Double.valueOf(p).longValue();
        } catch (Exception e) {
            return 0L;
        }
    }

    private Double parseRating(String r) {
        try {
            double percent = Double.parseDouble(r.replace("%", ""));
            return Math.round((percent / RATING_FACTOR) * 10.0) / 10.0;
        } catch (Exception e) {
            return 0.0;
        }
    }

    private Integer parseInteger(String s) {
        try {
            return Integer.parseInt(s.replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    @Override
    public MallType getMallType() {
        return MallType.ALI_EXPRESS;
    }
}