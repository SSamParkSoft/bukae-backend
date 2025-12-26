package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

@Schema(description = "상품 상세 정보 응답 (비디오 생성 및 상세 페이지용)")
public record ProductDetailResponse(
        @Schema(description = "상품 고유 ID") String productId,
        @Schema(description = "상품 제목") String title,
        @Schema(description = "메인 이미지 URL") String mainImageUrl,
        @Schema(description = "상세 이미지 리스트") List<String> smallImageUrls,
        @Schema(description = "상품 상세 페이지 URL") String detailUrl,
        @Schema(description = "현재 판매 가격") Long salePrice,
        @Schema(description = "할인 전 원본 가격") Long originalPrice,
        @Schema(description = "통화 단위", example = "KRW") String currency, // ⭐️ 추가됨!
        @Schema(description = "할인율") String discountRate,
        @Schema(description = "상점 이름") String shopName,
        @Schema(description = "상점 URL") String shopUrl,
        @Schema(description = "평점 (5.0 만점)") Double rating,
        @Schema(description = "최근 판매량") Integer lastestVolume,
        @Schema(description = "카테고리 명") String category,
        @Schema(description = "제휴 수익 링크") String promotionLink,
        @Schema(description = "프로모션 할인 코드") String promoCode,
        @Schema(description = "할인 코드 상세 혜택") String promoValue
) {}