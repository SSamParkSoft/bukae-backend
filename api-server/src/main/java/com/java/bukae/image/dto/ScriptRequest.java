package com.java.bukae.image.dto;

import com.java.bukae.image.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "AI 쇼츠 대본 생성 요청")
public class ScriptRequest {

    @NotNull(message = "상품 ID는 필수입니다.")
    @Schema(description = "대상 상품 ID (TSID)", example = "495829102938123")
    private Long productId;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 스타일 타입 (ENTERTAINMENT, INFORMATION 등)")
    private ShortsScriptType type;

    @Schema(description = "대본 생성에 사용할 이미지 ID 목록 (TSID)")
    private List<Long> imageIds;
}