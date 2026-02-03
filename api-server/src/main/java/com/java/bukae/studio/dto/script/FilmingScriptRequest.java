package com.java.bukae.studio.dto.script;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "촬영 가이드 대본 생성 요청 DTO")
public class FilmingScriptRequest {

    @NotNull(message = "상품 정보는 필수입니다.")
    @Schema(description = "선택된 상품 객체 (검색 결과에서 받은 객체 그대로 전달)", requiredMode = Schema.RequiredMode.REQUIRED)
    private ProductResponse product;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 분위기 설정", example = "VIRAL", requiredMode = Schema.RequiredMode.REQUIRED)
    private ShortsScriptType type;

    @Schema(description = "생성할 장면 수 (기본 5개)", example = "5", defaultValue = "5")
    private int sceneCount = 5;
}
