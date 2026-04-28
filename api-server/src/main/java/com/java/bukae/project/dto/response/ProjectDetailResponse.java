package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectView;
import io.swagger.v3.oas.annotations.media.Schema;

import java.time.LocalDateTime;
import java.util.UUID;

@Schema(description = "Project 상세 응답")
public record ProjectDetailResponse(
        UUID projectId,
        UUID userId,
        String status,
        String currentStep,
        String category,
        String title,
        String benchmarkUrl,
        UUID activeBriefVersionId,
        String activeWorkflowId,
        String activeRunId,
        UUID activeGenerationRequestId,
        String lastErrorCode,
        String lastErrorMessage,
        String briefStatus,
        String generationStatus,
        String lastSummary,
        FailureSurfaceResponse failure,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {

    public static ProjectDetailResponse from(Project project, ProjectView projectView) {
        return new ProjectDetailResponse(
                project.getProjectId(),
                project.getUserId(),
                project.getStatus().name(),
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                project.getTitle(),
                project.getBenchmarkUrl(),
                project.getActiveBriefVersionId(),
                project.getActiveWorkflowId(),
                project.getActiveRunId(),
                null,
                project.getLastErrorCode(),
                project.getLastErrorMessage(),
                projectView != null && projectView.getBriefStatus() != null ? projectView.getBriefStatus().name() : null,
                projectView != null && projectView.getGenerationStatus() != null
                        ? projectView.getGenerationStatus().name()
                        : null,
                projectView != null ? projectView.getLastSummary() : null,
                projectView != null && projectView.getLastFailureSummary() != null
                        ? new FailureSurfaceResponse(
                                project.getCurrentStep() != null ? project.getCurrentStep().name() : null,
                                projectView.getLastFailureCategory(),
                                projectView.getLastFailureSummary(),
                                projectView.getLastFailureRetryable(),
                                projectView.getLastFailureSuggestedAction(),
                                projectView.getLastFailureSource(),
                                projectView.getLastFailureOccurredAt(),
                                project.getLastErrorCode(),
                                project.getLastErrorMessage()
                        )
                        : null,
                project.getCreatedAt(),
                project.getUpdatedAt()
        );
    }
}
