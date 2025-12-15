package com.java.bukae.coupang.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;
import lombok.Data;

@Data
@Builder
@Schema(description = "쿠팡 상품 정보 응답 DTO")
public class CoupangProductDto {

    @Schema(description = "상품명", example = "Apple 2024 맥북 에어 13 M3")
    private String name;

    @Schema(description = "상품 가격 (원)", example = "1590000")
    private int price;

    @Schema(description = "상품 이미지 URL", example = "https://thumbnail.coupangcdn.com/thumbnails/remote/...")
    private String imageUrl;

    @Schema(description = "상품 구매 페이지 URL (파트너스 링크 아님)", example = "https://www.coupang.com/vp/products/12345")
    private String productUrl;

    @Schema(description = "로켓배송 가능 여부", example = "true")
    private boolean isRocket;
}