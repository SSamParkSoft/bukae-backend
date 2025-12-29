package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;
import io.swagger.v3.oas.annotations.media.Schema;

public record ProductSearchRequest(
        @Schema(description = "사용자 자연어 검색 쿼리", example = "가성비 캠핑 의자")
        String query,

        @Schema(description = "검색 대상 쇼핑몰", example = "ALI_EXPRESS")
        MallType targetMall,

        @Schema(description = "사용자별 트래킹 ID")
        String userTrackingId,

        @Schema(description = "요청 상품 개수 (기본 20, 최대 50)", example = "20")
        Integer pageSize  // ✨ 추가됨
) {}