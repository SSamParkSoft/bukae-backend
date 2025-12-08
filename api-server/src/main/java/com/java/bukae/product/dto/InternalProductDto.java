package com.java.bukae.product.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.List;

/**
 * 내부 상품 생성 로직을 위한 데이터 전송 객체
 */
@Getter
@Builder
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "내부 로직용 상품 생성 DTO")
public class InternalProductDto {

    @Schema(description = "상품명", example = "무선 마사지기 A")
    private String name;

    @Schema(description = "상품 설명", example = "강력한 진동 기능이 포함된...")
    private String description;

    @Schema(description = "이미지 URL 목록")
    private List<String> imageUrls;
}