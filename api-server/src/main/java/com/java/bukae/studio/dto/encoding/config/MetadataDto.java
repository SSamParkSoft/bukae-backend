package com.java.bukae.studio.dto.encoding.config;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Builder;

@Builder(toBuilder = true)
@Schema(description = "영상 생성 요청 메타데이터 (원본 출처 등)")
public record MetadataDto(

        @NotBlank
        @Schema(description = "상품 원본 URL", example = "https://www.coupang.com/vp/products/123456")
        String originalUrl,

        @Schema(description = "유저가 생성한 수익화 링크 (없으면 서버가 자동 생성 시도)", example = "https://link.coupang.com/a/bCdeF")
        String partnersLink,

        @NotBlank
        @Schema(description = "쇼핑몰 타입", example = "COUPANG")
        String mallType
) {}