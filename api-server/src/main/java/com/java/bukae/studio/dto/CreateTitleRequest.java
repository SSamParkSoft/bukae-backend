package com.java.bukae.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

@Schema(description = "영상 제목 및 설명 생성 요청 DTO")
public record CreateTitleRequest(

        @Schema(description = "상품 상세 설명 (500자 이내)", example = "이 무선 이어폰은 노이즈 캔슬링이 뛰어나고 배터리가 24시간 지속됩니다.", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "상품 설명은 필수입니다.")
        @Size(max = 500, message = "상품 설명은 500자 이내여야 합니다.")
        String productDescription,

        @Schema(description = "영상 전체 대본", example = "Scene 1: 안녕하세요! 오늘은 가성비 끝판왕을 소개합니다...", requiredMode = Schema.RequiredMode.REQUIRED)
        @NotBlank(message = "영상 대본은 필수입니다.")
        String script
) {
}