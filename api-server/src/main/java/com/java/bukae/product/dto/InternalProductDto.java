package com.java.bukae.product.dto;

import lombok.AllArgsConstructor;
import lombok.Getter;

import java.util.List;

/**
 * 내부 상품 생성 로직을 위한 데이터 전송 객체
 */
@Getter
@AllArgsConstructor
public class InternalProductDto {
    private String name;
    private String description;
    private List<String> imageUrls;
    // 필요에 따라 가격, 쇼핑몰 등 다른 필드 추가 가능
}
