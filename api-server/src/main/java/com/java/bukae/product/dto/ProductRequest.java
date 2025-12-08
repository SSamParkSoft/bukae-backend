package com.java.bukae.product.dto;

import com.fasterxml.jackson.databind.annotation.JsonSerialize;
import com.fasterxml.jackson.databind.ser.std.ToStringSerializer;
import com.java.bukae.product.entity.ShoppingMall;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.util.List;
import java.util.UUID;

@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "상품 생성 및 수정 요청")
public class ProductRequest {

    /**
     * 수정 시에만 필수입니다. 생성 시에는 null이어도 됩니다.
     * JS 정밀도 이슈 방지를 위해 String으로 받을 수도 있지만,
     * RequestBody는 JSON 파서가 처리하므로 Long으로 받아도 무방합니다.
     */
    @Schema(description = "상품 ID (수정 시 필수)", example = "495829102938123")
    private Long id;

    @NotBlank(message = "상품명은 필수입니다.")
    @Schema(description = "상품명", example = "초경량 노트북")
    private String name;

    @Schema(description = "상품 설명")
    private String description;

    @NotNull(message = "쇼핑몰 정보는 필수입니다.")
    @Schema(description = "쇼핑몰 유형", example = "COUPANG")
    private ShoppingMall shoppingMall;

    @Schema(description = "상품 별점")
    private Double rating;

    @Schema(description = "리뷰 수")
    private Integer reviewCount;

    @Schema(description = "가격")
    private Long price;

    @Schema(description = "연결할 이미지 ID 목록")
    private List<Long> imageIds;
}