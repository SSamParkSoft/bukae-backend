package com.java.bukae.project.dto.request;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;
import com.java.bukae.project.entity.ProjectPlatformType;

import java.util.Map;
import java.util.UUID;

@Schema(description = "생성 실행 요청")
public record CreateGenerationRequest(
        @Schema(description = "생성 기준 브리프 버전 ID. 생략 시 active brief 사용")
        UUID briefVersionId,

        @Size(max = 50, message = "generation_mode는 50자를 초과할 수 없습니다.")
        @Schema(description = "생성 모드", example = "single")
        String generationMode,

        @Positive(message = "variant_count는 1 이상이어야 합니다.")
        @Schema(description = "생성 variant 수", example = "1")
        Integer variantCount,

        @Schema(description = "retention 및 generation 결과의 권위 있는 플랫폼", example = "INSTAGRAM", requiredMode = Schema.RequiredMode.REQUIRED)
        ProjectPlatformType platformType,

        @Schema(description = "제작 방식. 생략 시 기존 standard 생성", example = "reference_template")
        String selectedCreationMode,

        @Schema(description = "레퍼런스 템플릿 생성 기준 benchmark analysis ID")
        UUID benchmarkAnalysisId,

        @Schema(description = "완료된 레퍼런스 템플릿 준비 ID")
        UUID referenceTemplatePreparationId,

        @Schema(description = "프론트가 편집한 레퍼런스 템플릿 슬롯/입력 payload. backend에서 크기를 제한한다.")
        Map<String, Object> referenceTemplatePayload
) {
    public CreateGenerationRequest(
            UUID briefVersionId,
            String generationMode,
            Integer variantCount,
            String selectedCreationMode,
            UUID benchmarkAnalysisId,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
        this(briefVersionId, generationMode, variantCount, null,
                selectedCreationMode, benchmarkAnalysisId, referenceTemplatePreparationId,
                referenceTemplatePayload);
    }

    public CreateGenerationRequest(UUID briefVersionId, String generationMode, Integer variantCount) {
        this(briefVersionId, generationMode, variantCount, null, null, null, null, null);
    }
}
