package com.java.bukae.studio.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;

@Schema(description = "영상 제목 생성 요청 DTO")
public record CreateTitleRequest(

        @Schema(description = "상품 설명", example = "이 무선 이어폰은 노이즈 캔슬링이 뛰어나고...")
        @NotBlank(message = "상품 설명은 필수입니다.")
        String productDescription,

        @Schema(description = "영상 전체 대본", example = "Scene 1: 안녕하세요! 오늘은...")
        @NotBlank(message = "영상 대본은 필수입니다.")
        String script
) {
}