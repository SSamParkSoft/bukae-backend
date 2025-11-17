package com.java.bookae.product.dto;

import com.java.bookae.product.entity.ShoppingMall;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;
import java.util.UUID;

/**
 * 상품 생성 및 수정을 위한 요청 DTO
 */
@Data
public class ProductRequest {

    /**
     * 상품명
     */
    @NotBlank(message = "Product name is required")
    private String name;

    /**
     * 상품 설명
     */
    private String description;

    /**
     * 상품이 등록된 쇼핑몰
     */
    @NotNull(message = "Shopping mall is required")
    private ShoppingMall shoppingMall;

    /**
     * 상품 별점
     */
    private Double rating;

    /**
     * 상품 리뷰 수
     */
    private Integer reviewCount;

    /**
     * 상품 가격
     */
    private Long price;

    /**
     * 상품에 연결할 이미지 ID 목록
     */
    private List<UUID> imageIds;
}
