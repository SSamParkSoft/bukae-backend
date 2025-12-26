package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "통합 상품 검색 응답 (상세 정보 포함)")
public record ProductResponse(
        @Schema(description = "상품 ID") String productId,
        @Schema(description = "상품명") String title,
        @Schema(description = "원가") Long originalPrice,
        @Schema(description = "판매가") Long salePrice,
        @Schema(description = "통화") String currency,
        @Schema(description = "할인율") String discountRate,
        @Schema(description = "대표 이미지 URL") String thumbnailUrl,
        @Schema(description = "상세 이미지 리스트 (영상 소스)") List<String> imageUrls,
        @Schema(description = "수익 링크") String affiliateLink,
        @Schema(description = "상품 상세 페이지 URL") String detailUrl,
        @Schema(description = "쇼핑몰 명칭") String mallName,
        @Schema(description = "상점명") String shopName,
        @Schema(description = "상점 URL") String shopUrl,
        @Schema(description = "카테고리 경로") String categoryPath,
        @Schema(description = "평점 (5.0 만점)") Double rating,
        @Schema(description = "최근 판매량") Integer salesVolume,
        @Schema(description = "수수료율 (%)") String commissionRate
) {}