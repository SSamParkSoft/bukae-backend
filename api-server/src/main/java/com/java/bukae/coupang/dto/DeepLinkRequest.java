package com.java.bukae.coupang.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import lombok.Data;

@Data
@Schema(description = "쿠팡 딥링크 생성 요청 DTO")
public class DeepLinkRequest {

    @NotBlank(message = "원본 쿠팡 URL은 필수입니다.")
    @Schema(
            description = "변환할 원본 쿠팡 상품 URL",
            example = "https://www.coupang.com/vp/products/789123?itemId=...",
            requiredMode = Schema.RequiredMode.REQUIRED
    )
    private String originalUrl;

    @Schema(description = "트래킹용 서브 ID (선택)", example = "bukae_video_101")
    private String subId;
}