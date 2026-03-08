package com.java.bukae.studio.dto.request;

import com.java.bukae.product.dto.ProductResponse;
import com.java.bukae.studio.dto.response.UserEditScriptResponse;
import com.java.bukae.studio.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "사용자 직접 촬영 2단계 가이드 생성 요청 DTO")
public class UserEditGuideRequest {

    @NotNull(message = "상품 정보는 필수입니다.")
    @Schema(description = "선택된 상품 객체", requiredMode = Schema.RequiredMode.REQUIRED)
    private ProductResponse product;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 분위기 설정", example = "VIRAL", requiredMode = Schema.RequiredMode.REQUIRED)
    private ShortsScriptType type;

    @NotEmpty(message = "이전 단계에서 생성된 대본 정보는 필수입니다.")
    @Schema(description = "1단계에서 생성된 대본 리스트", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<UserEditScriptResponse> previousScripts;
}
