package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * <h2>상품 검색 요청 명세</h2>
 * <p>사용자의 자연어 검색어와 대상 쇼핑몰 정보를 포함합니다.</p>
 */
@Schema(description = "상품 검색 요청 명세")
public record ProductSearchRequest(
        @Schema(description = "사용자 자연어 검색 쿼리", example = "10만원 이하의 가성비 캠핑 의자 추천해줘", requiredMode = Schema.RequiredMode.REQUIRED)
        String query,

        @Schema(description = "검색 대상 쇼핑몰 타입", example = "ALI_EXPRESS", requiredMode = Schema.RequiredMode.REQUIRED)
        MallType targetMall,

        @Schema(description = "사용자별 고유 제휴 트래킹 ID (미입력 시 시스템 기본값 사용)", example = "my_tracking_id_777")
        String userTrackingId
) {}