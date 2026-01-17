package com.java.bukae.studio.dto.script;

import com.java.bukae.studio.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
@Schema(description = "촬영 가이드 대본 생성 요청 DTO")
public class FilmingScriptRequest {

    @NotBlank(message = "영상 주제는 필수입니다.")
    @Schema(description = "상품명 또는 영상 주제", example = "매콤달콤 떡볶이 밀키트", requiredMode = Schema.RequiredMode.REQUIRED)
    private String topic;

    @NotBlank(message = "상세 설명은 필수입니다.")
    @Schema(description = "영상에 들어갈 핵심 키워드 및 설명", example = "조리가 간편하고 아이들도 좋아하는 달콤한 맛, 5분 완성", requiredMode = Schema.RequiredMode.REQUIRED)
    private String description;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 분위기 설정", example = "VIRAL", requiredMode = Schema.RequiredMode.REQUIRED)
    private ShortsScriptType type;

    @Schema(description = "생성할 장면 수 (기본 5개)", example = "5", defaultValue = "5")
    private int sceneCount = 5;
}
