package com.java.bukae.studio.dto.script;

import com.java.bukae.studio.entity.ShortsScriptType;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.util.List;

@Data
@Schema(description = "AI 대본 생성 요청 DTO (Stateless)")
public class ScriptRequest {

    @NotBlank(message = "영상 주제는 필수입니다.")
    @Schema(description = "상품명 또는 영상 주제", example = "매콤달콤 떡볶이 밀키트", requiredMode = Schema.RequiredMode.REQUIRED)
    private String topic;

    @NotBlank(message = "상세 설명은 필수입니다.")
    @Schema(description = "영상에 들어갈 핵심 키워드 및 설명", example = "조리가 간편하고 아이들도 좋아하는 달콤한 맛, 5분 완성", requiredMode = Schema.RequiredMode.REQUIRED)
    private String description;

    @NotNull(message = "대본 타입은 필수입니다.")
    @Schema(description = "대본 분위기 설정 (INFORMATION: 정보성, ENTERTAINMENT: 예능형, VIRAL: 바이럴)", example = "VIRAL", requiredMode = Schema.RequiredMode.REQUIRED)
    private ShortsScriptType type;

    @NotEmpty(message = "이미지 URL은 최소 1개 이상이어야 합니다.")
    @Schema(description = "분석할 이미지 URL 목록 (CDN 주소)", example = "[\"https://cdn.mysite.com/img1.jpg\", \"https://cdn.mysite.com/img2.jpg\"]", requiredMode = Schema.RequiredMode.REQUIRED)
    private List<String> imageUrls;
}