package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.Builder;

/**
 * <h2>상품 검색 작업 접수 확인서 (Search Receipt)</h2>
 * <p>
 * 사용자의 검색 요청이 서버에 정상적으로 접수되었음을 알리는 응답 객체입니다.
 * 본 응답의 <b>correlationId</b>는 작업의 수명 주기 동안 클라이언트와 서버를 연결하는 고유 식별자로 사용됩니다.
 * </p>
 */
@Builder
@Schema(description = "상품 검색 비동기 작업 접수 결과")
public record ProductSearchResponse(
        @Schema(
                description = "작업 추적 고유 ID. 이 ID를 사용하여 WebSocket 결과 채널을 구독해야 합니다.",
                example = "550e8400-e29b-41d4-a716-446655440000",
                requiredMode = Schema.RequiredMode.REQUIRED
        )
        String correlationId,

        @Schema(
                description = "현재 작업 상태 (ACCEPTED: 큐 등록 완료, PROCESSING: 분석 중, COMPLETED: 배달 완료)",
                example = "ACCEPTED",
                allowableValues = {"ACCEPTED", "PROCESSING", "COMPLETED", "FAILED"}
        )
        String status
) {
    /**
     * 기본 접수 응답 생성을 위한 팩토리 메서드
     * @param correlationId 생성된 작업 고유 ID
     * @return 상태값이 'ACCEPTED' 로 설정된 응답 객체
     */
    public static ProductSearchResponse of(String correlationId) {
        return ProductSearchResponse.builder()
                .correlationId(correlationId)
                .status("ACCEPTED")
                .build();
    }
}