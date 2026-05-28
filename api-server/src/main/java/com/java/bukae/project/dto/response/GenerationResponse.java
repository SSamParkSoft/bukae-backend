package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GenerationRequest;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Schema(description = "Generation 상태/결과 응답. 촬영가이드, 스크립트 preview, artifact 목록과 품질 surface를 포함한다.")
public record GenerationResponse(
        @Schema(description = "Project UUID")
        UUID projectId,
        @Schema(description = "Generation request UUID")
        UUID generationRequestId,
        @Schema(description = "생성 기준 brief version UUID")
        UUID briefVersionId,
        @Schema(description = "Generation 상태", example = "PREPARING", allowableValues = {
                "QUEUED", "PREPARING", "GENERATING_GUIDE", "GENERATING_SCRIPT", "REVIEWING", "COMPLETED", "FAILED", "CANCELLED"
        })
        String generationStatus,
        @Schema(description = "생성 모드", example = "single")
        String generationMode,
        @Schema(description = "생성 variant 수", example = "1")
        int variantCount,
        @Schema(description = "제작 방식", example = "reference_template")
        String selectedCreationMode,
        @Schema(description = "레퍼런스 템플릿 기준 benchmark analysis ID")
        UUID benchmarkAnalysisId,
        @Schema(description = "레퍼런스 템플릿 준비 ID")
        UUID referenceTemplatePreparationId,
        @Schema(description = "Prompt bundle version")
        String promptBundleVersion,
        @Schema(description = "Model route version")
        String modelRouteVersion,
        @Schema(description = "Guide artifact public URL. 없으면 null")
        String guideUrl,
        @Schema(description = "Script artifact public URL. 없으면 null")
        String scriptUrl,
        @Schema(description = """
                촬영가이드 preview raw surface. 완료 화면은 scenes, production_checklist, qa_surface를 우선 렌더링한다.
                scene 카드는 scene_no, title, visual, shot_type, duration_sec, narration, caption, props, checklist를 우선 사용한다.
                원문 다운로드/상세 보기는 artifacts endpoint를 사용한다.
                """, example = """
                {
                  "title": "반려동물 털 청소 전후 비교",
                  "scenes": [
                    {
                      "scene_no": 1,
                      "title": "문제 상황",
                      "visual": "소파 위 반려동물 털 클로즈업",
                      "shot_type": "close_up",
                      "duration_sec": 4,
                      "narration": "매일 청소해도 털이 계속 남나요?",
                      "caption": "반려동물 털, 매일 쌓입니다",
                      "props": ["소파", "반려동물 털", "로봇청소기"],
                      "checklist": ["같은 위치에서 before 컷 확보", "털이 잘 보이게 측면 조명 사용"]
                    }
                  ],
                  "production_checklist": ["촬영 전 소파 위 털을 충분히 노출", "동일 구도에서 전후 비교 촬영"],
                  "qa_surface": {
                    "warnings": ["전후 비교가 과장되어 보이지 않도록 동일 조명을 유지"]
                  }
                }
                """)
        Map<String, Object> guidePreview,
        @Schema(description = """
                Markdown script preview. 완료 화면에서는 첫 3~5개 scene/block을 미리 보여주고 전체 보기는 artifact endpoint를 사용한다.
                """, example = """
                # 반려동물 털 청소 전후 비교

                ## Scene 1. 문제 상황
                - Visual: 소파 위 반려동물 털 클로즈업
                - Narration: 매일 청소해도 털이 계속 남나요?
                - Caption: 반려동물 털, 매일 쌓입니다

                ## Scene 2. 제품 투입
                - Visual: 로봇청소기가 소파 아래로 진입
                - Narration: 이럴 때는 자동 먼지 비움 로봇청소기가 편합니다.
                """)
        String scriptPreview,
        @Schema(description = "생성 QA surface. warnings, blockers, score, recommended_action을 포함한다.", example = """
                {
                  "score": 0.86,
                  "warnings": ["CTA가 약하면 마지막 컷에서 제품명을 다시 노출하세요."],
                  "blockers": [],
                  "recommended_action": "approve",
                  "scene_alignment": {
                    "guide_script_match": true,
                    "missing_scene_numbers": []
                  }
                }
                """)
        Map<String, Object> qaSurface,
        @Schema(description = "품질/상태 평가 trace")
        Map<String, Object> evaluationTrace,
        @Schema(description = "AI/runtime latency trace")
        Map<String, Object> latencyTrace,
        @Schema(description = "generation 품질 리뷰 surface. approve/retry 판단에 필요한 verdict, summary, issues, recommended_action을 포함한다.", example = """
                {
                  "verdict": "PASS",
                  "summary": "촬영 가능한 전후 비교 구성이며 스크립트와 가이드가 일치합니다.",
                  "issues": [],
                  "warnings": ["전후 비교 컷은 동일 조명에서 촬영해야 합니다."],
                  "recommended_action": "approve",
                  "retryable": false
                }
                """)
        Map<String, Object> generationQualityReview,
        @Schema(description = "variant bundle surface. 여러 variant 생성 시 selected_variant_id, variants, scorecard, comparison_summary를 우선 렌더링한다.", example = """
                {
                  "selected_variant_id": "proof_first",
                  "comparison_summary": "대표안은 전후 비교 증명 컷을 앞에 배치해 신뢰도를 먼저 확보합니다.",
                  "variants": [
                    {
                      "variant_id": "proof_first",
                      "title": "전후 비교 중심",
                      "angle": "proof_first",
                      "artifact_type": "SCRIPT_MD",
                      "overall_score": 0.86,
                      "scorecard": {
                        "hook_strength": 0.84,
                        "proof_strength": 0.91,
                        "cta_clarity": 0.8
                      }
                    }
                  ],
                  "selected_variant_scorecard": {
                    "variant_id": "proof_first",
                    "strengths": ["증명 장면이 빠르게 등장함"],
                    "weaknesses": ["CTA 문구는 조금 더 직접화 가능"]
                  }
                }
                """)
        Map<String, Object> variantBundle,
        @Schema(description = "생성된 artifact metadata 목록")
        List<GeneratedArtifactResponse> artifacts,
        @Schema(description = "마지막 에러 코드. 실패가 아니면 null")
        String lastErrorCode,
        @Schema(description = "마지막 에러 메시지. 실패가 아니면 null")
        String lastErrorMessage,
        @Schema(description = "generation failure surface. null이면 현재 표시할 장애 없음")
        FailureSurfaceResponse failure,
        @Schema(description = "Project status")
        String projectStatus,
        @Schema(description = "현재 project step")
        String currentStep,
        @Schema(description = "생성 시작 일시")
        LocalDateTime startedAt,
        @Schema(description = "생성 완료 일시. 완료 전이면 null")
        LocalDateTime completedAt,
        @Schema(description = "수정 일시")
        LocalDateTime updatedAt
) {
    public GenerationResponse(
            UUID projectId,
            UUID generationRequestId,
            UUID briefVersionId,
            String generationStatus,
            String generationMode,
            int variantCount,
            String promptBundleVersion,
            String modelRouteVersion,
            String guideUrl,
            String scriptUrl,
            Map<String, Object> guidePreview,
            String scriptPreview,
            Map<String, Object> qaSurface,
            Map<String, Object> evaluationTrace,
            Map<String, Object> latencyTrace,
            Map<String, Object> generationQualityReview,
            Map<String, Object> variantBundle,
            List<GeneratedArtifactResponse> artifacts,
            String lastErrorCode,
            String lastErrorMessage,
            FailureSurfaceResponse failure,
            String projectStatus,
            String currentStep,
            LocalDateTime startedAt,
            LocalDateTime completedAt,
            LocalDateTime updatedAt
    ) {
        this(
                projectId,
                generationRequestId,
                briefVersionId,
                generationStatus,
                generationMode,
                variantCount,
                "standard",
                null,
                null,
                promptBundleVersion,
                modelRouteVersion,
                guideUrl,
                scriptUrl,
                guidePreview,
                scriptPreview,
                qaSurface,
                evaluationTrace,
                latencyTrace,
                generationQualityReview,
                variantBundle,
                artifacts,
                lastErrorCode,
                lastErrorMessage,
                failure,
                projectStatus,
                currentStep,
                startedAt,
                completedAt,
                updatedAt
        );
    }

    public static GenerationResponse from(
            GenerationRequest generationRequest,
            String guideUrl,
            String scriptUrl,
            Map<String, Object> guidePreview,
            String scriptPreview,
            List<GeneratedArtifactResponse> artifacts,
            FailureSurfaceResponse failure,
            String projectStatus,
            String currentStep
    ) {
        Map<String, Object> safeGuidePreview = guidePreview != null ? guidePreview : Map.of();
        String safeScriptPreview = scriptPreview != null ? scriptPreview : "";
        List<GeneratedArtifactResponse> safeArtifacts = artifacts != null ? artifacts : List.of();
        return new GenerationResponse(
                generationRequest.getProjectId(),
                generationRequest.getGenerationRequestId(),
                generationRequest.getBriefVersionId(),
                generationRequest.getStatus().name(),
                generationRequest.getGenerationMode(),
                generationRequest.getVariantCount(),
                com.java.bukae.project.entity.SelectedCreationMode
                        .defaultIfNull(generationRequest.getSelectedCreationMode())
                        .wireValue(),
                generationRequest.getBenchmarkAnalysisId(),
                generationRequest.getReferenceTemplatePreparationId(),
                generationRequest.getPromptBundleVersion(),
                generationRequest.getModelRouteVersion(),
                guideUrl,
                scriptUrl,
                safeGuidePreview,
                safeScriptPreview,
                copyObjectMap(safeGuidePreview.get("qa_surface")),
                copyObjectMap(safeGuidePreview.get("evaluation_trace")),
                copyObjectMap(safeGuidePreview.get("latency_trace")),
                copyObjectMap(safeGuidePreview.get("generation_quality_review")),
                copyObjectMap(safeGuidePreview.get("variant_bundle")),
                safeArtifacts,
                generationRequest.getLastErrorCode(),
                generationRequest.getLastErrorMessage(),
                failure,
                projectStatus,
                currentStep,
                generationRequest.getStartedAt(),
                generationRequest.getCompletedAt(),
                generationRequest.getUpdatedAt()
        );
    }

    private static Map<String, Object> copyObjectMap(Object rawValue) {
        if (!(rawValue instanceof Map<?, ?> source)) {
            return Map.of();
        }
        Map<String, Object> normalized = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : source.entrySet()) {
            if (entry.getKey() != null) {
                normalized.put(entry.getKey().toString(), entry.getValue());
            }
        }
        return normalized;
    }
}
