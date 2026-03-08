package com.java.bukae.studio.dto.request;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "AI 대본 생성 요청 DTO (Stateless)")
public class AutoCreateScriptRequest {

    @NotNull(message = "상품 정보는 필수입니다.")
    @Schema(description = "선택된 상품 객체 (검색 결과에서 받은 객체 그대로 전달)", requiredMode = Schema.RequiredMode.REQUIRED)
    private ProductResponse product;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 분위기 설정 (INFORMATION: 정보성, ENTERTAINMENT: 예능형, VIRAL: 바이럴)", example = "VIRAL", requiredMode = Schema.RequiredMode.REQUIRED)
    private ShortsScriptType type;

    @NotEmpty(message = "이미지 URL은 최소 1개 이상이어야 합니다.")
    @Schema(description = "분석할 이미지 URL 목록 (CDN 주소)", example = "[\"https://cdn.mysite.com/img1.jpg\", \"https://cdn.mysite.com/img2.jpg\"]", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> imageUrls;
}
