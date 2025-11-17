package com.java.bookae.product.dto;

import com.java.bookae.image.dto.ImageResponse;
import com.java.bookae.product.entity.ShoppingMall;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

/**
 * 상품 정보 조회를 위한 응답 DTO
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProductResponse {

    /**
     * 상품 ID
     */
    private UUID id;

    /**
     * 상품명
     */
    private String name;

    /**
     * 상품 설명
     */
    private String description;

    /**
     * 상품이 등록된 쇼핑몰
     */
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
     * 상품에 포함된 이미지 정보 목록
     */
    private List<ImageResponse> images;
}
