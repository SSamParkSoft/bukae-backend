package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * <h2>상품 검색 결과 상세 정보</h2>
 * <p>쇼핑몰별 API 응답을 서비스 표준 규격으로 정규화한 데이터 객체입니다.</p>
 */
@Schema(description = "상품 검색 결과 상세 정보")
public record ProductResponse(
        @Schema(description = "상품 고유 식별자 (JS 정밀도 이슈 방지를 위해 String 권장)", example = "1005008258420018")
        String productId,

        @Schema(description = "상품명 (LLM 또는 몰 원본 제목)", example = "디즈니 스티치 무소음 게이밍 마우스 패드")
        String title,

        @Schema(description = "할인 전 원가 (정수형)", example = "15900")
        Long originalPrice,

        @Schema(description = "최종 판매가 (할인가)", example = "9900")
        Long salePrice,

        @Schema(description = "통화 단위", example = "KRW")
        String currency,

        @Schema(description = "상품 대표 이미지 URL", example = "https://ae-pic-a1.aliexpress-media.com/kf/S50deecf.jpg")
        String thumbnailUrl,

        @Schema(description = "개인 제휴 트래킹 ID가 포함된 최종 수익 링크", example = "https://s.click.aliexpress.com/e/_oE...")
        String affiliateLink,

        @Schema(description = "판매 쇼핑몰 명칭", example = "AliExpress")
        String mallName,

        @Schema(description = "상품 평점 (5.0 만점 기준 정규화)", example = "4.7")
        Double rating
) {}