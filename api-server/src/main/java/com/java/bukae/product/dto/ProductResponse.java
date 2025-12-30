package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.List;

/**
 * <h2>[통합 상품 검색 응답 규격]</h2>
 * <p>
 * 이 DTO는 멀티 쇼핑몰(AliExpress, Coupang)의 API 응답을 단일 인터페이스로 통합한 객체입니다.
 * <b>쇼핑몰 공급사마다 제공하는 데이터 필드가 상이하므로</b> 필드별 [몰별 가용성] 설명을 반드시 확인하십시오.
 * </p>
 */
@Schema(
        name = "ProductResponse",
        description = "쇼핑몰 통합 검색 결과 상세 정보. 몰별 데이터 가용성에 따라 일부 필드는 null일 수 있음"
)
public record ProductResponse(

        @Schema(description = "쇼핑몰 자체 상품 식별 코드 (Internal ID)",
                example = "100500612345", requiredMode = Schema.RequiredMode.REQUIRED)
        String productId,

        @Schema(description = "상품명. 사용자 검색 의도에 맞게 최적화된 명칭",
                example = "가성비 캠핑 의자", requiredMode = Schema.RequiredMode.REQUIRED)
        String title,

        @Schema(description = "할인 전 원가. [쿠팡: 미지원(null)], [알리: 지원]. UI 에서 취소선 표시 여부 결정 시 사용",
                example = "50000", nullable = true)
        Long originalPrice,

        @Schema(description = "최종 판매가. 사용자가 실제로 결제하게 될 실구매가 (필수)",
                example = "35000", requiredMode = Schema.RequiredMode.REQUIRED)
        Long salePrice,

        @Schema(description = "통화 단위 (ISO 4217). 한국 서비스의 경우 'KRW' 고정",
                example = "KRW", defaultValue = "KRW")
        String currency,

        @Schema(description = "할인율 문자열. [쿠팡: 미지원(null)], [알리: 지원]. 퍼센트 기호(%) 포함 문자열",
                example = "30%", nullable = true)
        String discountRate,

        @Schema(description = "대표 이미지 URL. 리스트의 첫 번째 이미지(imageUrls[0])와 동일함",
                example = "https://img.ali.com/product/123.jpg", requiredMode = Schema.RequiredMode.REQUIRED)
        String thumbnailUrl,

        @Schema(description = "상세 이미지 리스트. [알리: 5~10장], [쿠팡: 대표 이미지 1장을 리스트로 래핑하여 제공]",
                example = "[\"https://img.com/1.jpg\", \"https://img.com/2.jpg\"]")
        List<String> imageUrls,

        @Schema(description = "수익 발생을 위한 제휴(Affiliate) 링크. 클릭 시 실제 수익이 집계되는 최종 이동 경로",
                example = "https://link.coupang.com/re/AFFSDP?lptag=AF123...", requiredMode = Schema.RequiredMode.REQUIRED)
        String affiliateLink,

        @Schema(description = "원본 상세 페이지 URL. 수익과 무관한 상품 참조용 원본 주소",
                example = "https://www.aliexpress.com/item/123.html")
        String detailUrl,

        @Schema(description = "데이터 출처 쇼핑몰 명칭. 필드 가용성 판단의 기준",
                allowableValues = {"ALI_EXPRESS", "COUPANG"}, example = "COUPANG", requiredMode = Schema.RequiredMode.REQUIRED)
        String mallName,

        @Schema(description = "상점명. [알리: 지원], [쿠팡: 미지원(null)]",
                example = "Nike Official Store", nullable = true)
        String shopName,

        @Schema(description = "상점 URL. [알리: 지원], [쿠팡: 미지원(null)]",
                example = "https://naturehike.aliexpress.com", nullable = true)
        String shopUrl,

        @Schema(description = "카테고리 경로. '>' 구분자로 계층 표시",
                example = "스포츠/레저 > 캠핑 > 의자", nullable = true)
        String categoryPath,

        @Schema(description = "사용자 평점. 서버에서 5.0 만점 기준으로 정규화하여 제공함",
                example = "4.8", defaultValue = "0.0")
        Double rating,

        @Schema(description = "최근 판매량 지표. [알리: 지원], [쿠팡: 미지원(null)]. 인기도 정렬 시 보조 지표로 사용",
                example = "1500", nullable = true)
        Integer salesVolume,

        @Schema(description = "수수료율. 운영 및 정산 확인용 데이터 (수익성 지표)",
                example = "3.5%", nullable = true)
        String commissionRate
) {}