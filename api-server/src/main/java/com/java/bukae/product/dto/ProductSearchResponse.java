package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

/**
 * <h2>상품 검색 작업 접수 응답 DTO</h2>
 */
@Builder
@Schema(description = "상품 검색 비동기 작업 접수 결과")
public record ProductSearchResponse(
        @Schema(description = "작업 추적 고유 ID (WebSocket 구독 시 필요)", example = "550e8400-e29b-41d4-a716-446655440000")
        String correlationId,

        @Schema(description = "작업 상태", example = "ACCEPTED")
        String status
) {
    public static ProductSearchResponse of(String correlationId) {
        return ProductSearchResponse.builder()
                .correlationId(correlationId)
                .status("ACCEPTED")
                .build();
    }
}