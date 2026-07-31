package com.java.bukae.project.dto.request;

import com.fasterxml.jackson.annotation.JsonIgnore;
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
        Map<String, Object> referenceTemplatePayload,

        @Schema(description = "직접 생성 요청 source type. 현재는 BENCHMARK만 지원한다.", example = "BENCHMARK")
        String sourceType,

        @Schema(description = "직접 생성 출력 profile. 현재는 SHOOTING_GUIDE_SCRIPT_V1만 지원한다.", example = "SHOOTING_GUIDE_SCRIPT_V1")
        String outputProfile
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
                referenceTemplatePayload, null, null);
    }

    public CreateGenerationRequest(UUID briefVersionId, String generationMode, Integer variantCount) {
        this(briefVersionId, generationMode, variantCount, null, null, null, null, null, null, null);
    }

    public CreateGenerationRequest(
            UUID briefVersionId,
            String generationMode,
            Integer variantCount,
            ProjectPlatformType platformType,
            String selectedCreationMode,
            UUID benchmarkAnalysisId,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
        this(briefVersionId, generationMode, variantCount, platformType,
                selectedCreationMode, benchmarkAnalysisId, referenceTemplatePreparationId,
                referenceTemplatePayload, null, null);
    }

    public static CreateGenerationRequest directBenchmark(UUID benchmarkAnalysisId) {
        return new CreateGenerationRequest(
                null,
                null,
                null,
                null,
                null,
                benchmarkAnalysisId,
                null,
                null,
                "BENCHMARK",
                "SHOOTING_GUIDE_SCRIPT_V1"
        );
    }

    @JsonIgnore
    public boolean isDirectBenchmark() {
        return sourceType != null && !sourceType.isBlank();
    }
}
