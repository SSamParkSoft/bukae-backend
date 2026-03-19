package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.GenerationRequest;

import java.time.LocalDateTime;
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
        List<GeneratedArtifactResponse> artifacts,
        String lastErrorCode,
        String lastErrorMessage,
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
                artifacts,
                generationRequest.getLastErrorCode(),
                generationRequest.getLastErrorMessage(),
                projectStatus,
                currentStep,
                generationRequest.getStartedAt(),
                generationRequest.getCompletedAt(),
                generationRequest.getUpdatedAt()
        );
    }
}
