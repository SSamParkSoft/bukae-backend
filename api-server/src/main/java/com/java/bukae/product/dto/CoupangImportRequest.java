package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
@Schema(description = "쿠팡 상품 가져오기(Import) 요청")
public class CoupangImportRequest {

    @NotBlank
    @Schema(description = "쿠팡 상품 URL (파트너스 링크 아님, 원본 URL)", example = "https://www.coupang.com/vp/products/...")
    private String productUrl;

    @NotBlank
    @Schema(description = "상품명", example = "제스파 수면 마사지기")
    private String name;

    @Schema(description = "가격", example = "35000")
    private Long price;

    @Schema(description = "메인 썸네일 이미지 URL (API 검색 결과에 있던 것)")
    private String mainImageUrl;
}