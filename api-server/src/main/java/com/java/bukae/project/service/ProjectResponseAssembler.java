package com.java.bukae.project.service;

import com.java.bukae.project.dto.response.FailureSurfaceResponse;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.entity.GenerationView;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.GenerationViewRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.List;

@Component
@RequiredArgsConstructor
public class ProjectResponseAssembler {

    private final GenerationViewRepository generationViewRepository;

    public ProjectDetailResponse toProjectDetail(Project project, ProjectView projectView) {
        GenerationView generationView = generationViewRepository.findById(project.getProjectId()).orElse(null);
        return new ProjectDetailResponse(
                project.getProjectId(),
                project.getUserId(),
                project.getStatus().name(),
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                project.getTitle(),
                project.getBenchmarkUrl(),
                project.getPlatformType() != null ? project.getPlatformType().name() : null,
                project.getActiveBriefVersionId(),
                project.getActiveWorkflowId(),
                project.getActiveRunId(),
                generationView != null ? generationView.getGenerationRequestId() : null,
                project.getLastErrorCode(),
                project.getLastErrorMessage(),
                projectView != null && projectView.getBriefStatus() != null ? projectView.getBriefStatus().name() : null,
                projectView != null && projectView.getGenerationStatus() != null
                        ? projectView.getGenerationStatus().name()
                        : null,
                projectView != null ? projectView.getLastSummary() : null,
                buildFailureSurface(project, projectView),
                project.getCreatedAt(),
                project.getUpdatedAt()
        );
    }

    public List<ProjectTimelineEventResponse> toTimelineResponses(List<ProjectEvent> events) {
        return events.stream()
                .map(this::toTimelineResponse)
                .toList();
    }

    public ProjectTimelineEventResponse toTimelineResponse(ProjectEvent event) {
        return new ProjectTimelineEventResponse(
                event.getProjectEventId(),
                event.getEventType().name(),
                event.getEventSummary(),
                event.getPayload(),
                event.getCreatedAt()
        );
    }

    private FailureSurfaceResponse buildFailureSurface(Project project, ProjectView projectView) {
        if (projectView == null || projectView.getLastFailureSummary() == null) {
            return null;
        }

        return new FailureSurfaceResponse(
                project.getCurrentStep() != null ? project.getCurrentStep().name() : null,
                projectView.getLastFailureCategory(),
                projectView.getLastFailureSummary(),
                projectView.getLastFailureRetryable(),
                projectView.getLastFailureSuggestedAction(),
                projectView.getLastFailureSource(),
                projectView.getLastFailureOccurredAt(),
                project.getLastErrorCode(),
                project.getLastErrorMessage()
        );
    }
}
