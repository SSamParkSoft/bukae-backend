package com.java.bukae.product.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.java.bukae.image.dto.ImageResponse;
import com.java.bukae.product.entity.Product;
import com.java.bukae.product.entity.ShoppingMall;
import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.stream.Collectors;

/**
 * 상품 정보 조회를 위한 응답 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "상품 조회 응답")
public class ProductResponse {

    @Schema(description = "상품 ID (TSID)", type = "string", example = "495829102938123")
    @JsonSerialize(using = ToStringSerializer.class)
    private Long id;

    @Schema(description = "상품명")
    private String name;

    @Schema(description = "상품 설명")
    private String description;

    @Schema(description = "쇼핑몰 유형")
    private ShoppingMall shoppingMall;

    @Schema(description = "별점")
    private Double rating;

    @Schema(description = "리뷰 수")
    private Integer reviewCount;

    @Schema(description = "가격")
    private Long price;

    @Schema(description = "이미지 목록")
    private List<ImageResponse> images;

    public static ProductResponse from(Product product) {
        return ProductResponse.builder()
                .id(product.getId())
                .name(product.getName())
                .description(product.getDescription())
                .shoppingMall(product.getShoppingMall())
                .rating(product.getRating())
                .reviewCount(product.getReviewCount())
                .price(product.getPrice())
                .images(product.getImages().stream()
                        .map(image -> ImageResponse.builder()
                                .id(image.getId())
                                .url(image.getUrl())
                                .build())
                        .collect(Collectors.toList()))
                .build();
    }
}