package com.java.bukae.project.dto.request;

import com.java.bukae.project.entity.ReferenceUsageMode;
import com.java.bukae.project.entity.SelectedCreationMode;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.Map;
import java.util.UUID;

@Schema(description = "기획 프리세팅 제출 요청")
public record SubmitIntakeRequest(
        @NotBlank(message = "카테고리는 필수입니다.")
        @Schema(description = "콘텐츠 카테고리", example = "PRODUCT_PROMOTION")
        String category,

        @Valid
        @NotNull(message = "payload는 필수입니다.")
        IntakePayload payload
) {

    @Schema(description = "기획 프리세팅 payload")
    public record IntakePayload(
            @Size(max = 100, message = "카테고리 직접 입력은 100자를 초과할 수 없습니다.")
            @Schema(description = "카테고리 직접 입력 또는 UI alias 라벨", example = "인터뷰/토크형")
            String categoryCustom,

            @Size(max = 100, message = "영상 노출 범위는 100자를 초과할 수 없습니다.")
            @Schema(description = "영상 노출 범위", example = "face-cam")
            String faceExposurePlan,

            @Size(max = 100, message = "영상 노출 범위 직접 입력은 100자를 초과할 수 없습니다.")
            @Schema(description = "영상 노출 범위 직접 입력", example = "얼굴은 거의 안 나오고 손만 간헐적으로 등장")
            String faceExposureCustom,

            @Positive(message = "목표 길이는 1초 이상이어야 합니다.")
            @Schema(description = "목표 길이(초)", example = "60")
            Integer targetDurationSec,

            @Schema(description = "직접 촬영 예정 여부", example = "false")
            Boolean shootPlanned,

            @Size(max = 2000, message = "촬영 환경은 2000자를 초과할 수 없습니다.")
            @Schema(description = "직접 촬영 예정일 때의 촬영 환경/가능 장면", example = "집 거실에서 제품 사용 장면 촬영 가능")
            String shootEnvironment,

            @Size(max = 2000, message = "핵심 소재는 2000자를 초과할 수 없습니다.")
            @Schema(description = "영상에 활용할 핵심 소재/보유 소스", example = "앱 화면 녹화, 실제 사용 장면, 기존 후기 캡처")
            String coreMaterial,

            @Schema(
                    description = "레퍼런스 활용 방식",
                    example = "inspiration_only",
                    allowableValues = {"structure_transfer", "inspiration_only"}
            )
            ReferenceUsageMode referenceUsageMode,

            @Size(max = 2000, message = "레퍼런스 집중 포인트는 2000자를 초과할 수 없습니다.")
            @Schema(description = "레퍼런스에서 참고하고 싶은 구체 포인트", example = "초반 훅 구조와 장면 전환 리듬")
            String referenceFocusPoint,

            @Schema(description = "선택한 제작 방식. 레퍼런스 템플릿 선택 시 reference_template", example = "reference_template")
            SelectedCreationMode selectedCreationMode,

            @Schema(description = "선택한 레퍼런스 템플릿 준비 ID")
            UUID referenceTemplatePreparationId,

            @Schema(description = "레퍼런스 템플릿 선택 시 planning에 넘길 슬롯/입력 payload")
            Map<String, Object> referenceTemplatePayload
    ) {
        public IntakePayload {
            referenceUsageMode = ReferenceUsageMode.defaultIfNull(referenceUsageMode);
        }

        public IntakePayload(
                String categoryCustom,
                String faceExposurePlan,
                String faceExposureCustom,
                Integer targetDurationSec,
                Boolean shootPlanned,
                String shootEnvironment,
                String coreMaterial
        ) {
            this(
                    categoryCustom,
                    faceExposurePlan,
                    faceExposureCustom,
                    targetDurationSec,
                    shootPlanned,
                    shootEnvironment,
                    coreMaterial,
                    ReferenceUsageMode.INSPIRATION_ONLY,
                    null,
                    null,
                    null,
                    null
            );
        }

        public IntakePayload(
                String categoryCustom,
                String faceExposurePlan,
                String faceExposureCustom,
                Integer targetDurationSec,
                Boolean shootPlanned,
                String shootEnvironment,
                String coreMaterial,
                ReferenceUsageMode referenceUsageMode,
                String referenceFocusPoint
        ) {
            this(
                    categoryCustom,
                    faceExposurePlan,
                    faceExposureCustom,
                    targetDurationSec,
                    shootPlanned,
                    shootEnvironment,
                    coreMaterial,
                    referenceUsageMode,
                    referenceFocusPoint,
                    null,
                    null,
                    null
            );
        }
    }
}
