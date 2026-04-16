package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GenerationRequest;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record GenerationResponse(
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
        return new GenerationResponse(
                generationRequest.getProjectId(),
                generationRequest.getGenerationRequestId(),
                generationRequest.getBriefVersionId(),
                generationRequest.getStatus().name(),
                generationRequest.getGenerationMode(),
                generationRequest.getVariantCount(),
                generationRequest.getPromptBundleVersion(),
                generationRequest.getModelRouteVersion(),
                guideUrl,
                scriptUrl,
                guidePreview,
                scriptPreview,
                copyObjectMap(guidePreview.get("qa_surface")),
                copyObjectMap(guidePreview.get("evaluation_trace")),
                copyObjectMap(guidePreview.get("latency_trace")),
                copyObjectMap(guidePreview.get("generation_quality_review")),
                copyObjectMap(guidePreview.get("variant_bundle")),
                artifacts,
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
