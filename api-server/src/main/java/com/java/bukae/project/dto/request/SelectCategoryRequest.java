package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "콘텐츠 카테고리 선택 요청")
public record SelectCategoryRequest(
        @NotBlank(message = "카테고리는 필수입니다.")
        @Schema(description = "콘텐츠 카테고리", example = "PRODUCT_PROMOTION")
        String category
) {
}
