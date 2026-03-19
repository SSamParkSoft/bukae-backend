package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Size;

@Schema(description = "새 Project 생성 요청")
public record ProjectCreateRequest(
        @Size(max = 200, message = "프로젝트 제목은 200자를 초과할 수 없습니다.")
        @Schema(description = "프로젝트 제목", example = "원룸 청소기 벤치마크 테스트")
        String title,

        @Size(max = 1000, message = "프로젝트 메모는 1000자를 초과할 수 없습니다.")
        @Schema(description = "내부 메모", example = "상품홍보 플로우 검증용")
        String memo,

        @Size(max = 100, message = "테스트 라벨은 100자를 초과할 수 없습니다.")
        @Schema(description = "테스트 식별 라벨", example = "qa-e2e-01")
        String testLabel
) {
}
