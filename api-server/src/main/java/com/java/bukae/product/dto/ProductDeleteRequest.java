package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "상품 삭제 요청")
public class ProductDeleteRequest {

    @NotNull(message = "삭제할 상품 ID는 필수입니다.")
    @Schema(description = "삭제할 상품 ID (TSID)", example = "495829102938123")
    private Long id;
}