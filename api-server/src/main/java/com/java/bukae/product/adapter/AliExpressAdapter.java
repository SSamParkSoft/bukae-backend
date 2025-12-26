package com.java.bukae.product.adapter;

import com.java.bukae.product.dto.*;
import com.java.bukae.product.entity.MallType;
import com.java.bukae.product.infrastructure.aliexpress.AliExpressClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.util.Collections;
import java.util.List;
import java.util.stream.Collectors;

@Slf4j
@Component
@RequiredArgsConstructor
public class AliExpressAdapter implements ShoppingAdapter {

    private final AliExpressClient aliExpressClient;
    private static final String MALL_NAME = "AliExpress";
    private static final double RATING_FACTOR = 20.0;

    @Override
    public List<ProductResponse> search(SearchIntent intent, String userTrackingId) {
        String keyword = CollectionUtils.isEmpty(intent.keywords()) ? "" : intent.keywords().get(0);
        if (!StringUtils.hasText(keyword)) return Collections.emptyList();

        int limit = (intent.pageSize() != null) ? intent.pageSize() : 20;

        try {
            AliSearchRawResponse raw = aliExpressClient.fetchFromAliApi(keyword, intent.maxPrice(), userTrackingId, limit);
            return raw.getProducts().stream()
                    .map(this::mapToProductResponse)
                    .collect(Collectors.toList());
        } catch (Exception e) {
            log.error("❌ [Ali Adapter] 검색 장애: {}", e.getMessage());
            return Collections.emptyList();
        }
    }

    private ProductResponse mapToProductResponse(AliSearchRawItem item) {
        // 상세 이미지 리스트 (없을 시 메인 이미지 폴백)
        List<String> images = item.getSmallImageUrls();
        if (images.isEmpty()) images = List.of(item.getProductMainImageUrl());

        // 카테고리 경로 조합
        String categoryPath = String.format("%s > %s", item.getCategoryName1(), item.getCategoryName2());

        return new ProductResponse(
                String.valueOf(item.getProductId()),
                item.getProductTitle(),
                parsePrice(item.getOriginalPrice()),
                parsePrice(item.getSalePrice()),
                item.getCurrency() != null ? item.getCurrency() : "KRW",
                item.getDiscount(),
                item.getProductMainImageUrl(),
                images,
                item.getPromotionLink(),
                item.getProductDetailUrl(),
                MALL_NAME,
                item.getShopName(),
                item.getShopUrl(),
                categoryPath,
                parseRating(item.getEvaluateRate()),
                parseInteger(item.getLastestVolume()),
                item.getCommissionRate()
        );
    }

    private Long parsePrice(String p) {
        try { return Double.valueOf(p).longValue(); } catch (Exception e) { return 0L; }
    }

    private Double parseRating(String r) {
        try {
            double p = Double.parseDouble(r.replace("%", ""));
            return Math.round((p / RATING_FACTOR) * 10.0) / 10.0;
        } catch (Exception e) { return 0.0; }
    }

    private Integer parseInteger(String s) {
        try { return Integer.parseInt(s.replaceAll("[^0-9]", "")); } catch (Exception e) { return 0; }
    }

    @Override public MallType getMallType() { return MallType.ALI_EXPRESS; }
}