package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * <h2>상품 검색 비동기 작업 메시지</h2>
 * <p>비동기 파이프라인 내에서 검색 컨텍스트를 유지하기 위한 메시지 규격입니다.</p>
 */
@Schema(description = "내부 비동기 처리용 검색 작업 메시지")
public record SearchTaskMessage(
        @Schema(description = "작업 추적을 위한 고유 상관관계 ID (UUID)", example = "550e8400-e29b-41d4-a716-446655440000")
        String correlationId,

        @Schema(description = "분석 대상 원문 쿼리")
        String query,

        @Schema(description = "대상 쇼핑몰 타입")
        MallType targetMall,

        @Schema(description = "작업 요청자의 제휴 트래킹 ID")
        String userTrackingId
) {}