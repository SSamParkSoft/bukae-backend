package com.java.bukae.coupang.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
@Schema(description = "쿠팡 딥링크 생성 결과 DTO")
public class DeepLinkResponse {

    @Schema(description = "요청했던 원본 URL", example = "https://www.coupang.com/vp/products/...")
    private String originalUrl;

    @Schema(description = "생성된 단축 파트너스 링크 (수익화 가능)", example = "https://link.coupang.com/a/bCdeF")
    private String shortenUrl;
}