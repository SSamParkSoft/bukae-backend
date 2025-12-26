package com.java.bukae.product.dto;

import com.java.bukae.product.entity.MallType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record ProductDetailRequest(
        @Schema(description = "알리 상품 ID", example = "33006951782")
        @NotBlank String productId,

        @Schema(description = "대상 쇼핑몰", example = "ALI_EXPRESS")
        @NotNull MallType targetMall,

        @Schema(description = "개인 제휴 트래킹 ID", example = "bukae_2025")
        String userTrackingId
) {}
