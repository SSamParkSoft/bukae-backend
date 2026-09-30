package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.observability.service.ProductEventRecorder;
import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.entity.GenerationStatus;
import com.java.bukae.project.entity.PlanningStatus;
import com.java.bukae.project.entity.ReferenceTemplatePreparationStatus;
import com.java.bukae.project.repository.GenerationRequestRepository;
import com.java.bukae.project.repository.PlanningSessionRepository;
import com.java.bukae.project.repository.ReferenceTemplatePreparationRepository;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowOutboxService;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.plan.PlanAccessService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ProjectRetentionGuard projectRetentionGuard;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;
    private final ProjectResponseAssembler projectResponseAssembler;
    private final ProductEventRecorder productEventRecorder;
    private final GenerationRequestRepository generationRequestRepository;
    private final PlanningSessionRepository planningSessionRepository;
    private final ReferenceTemplatePreparationRepository referenceTemplatePreparationRepository;
    private final PlanAccessService planAccessService;
    private final AccountLifecycleFence lifecycleFence;

    @Transactional
    public ProjectDetailResponse createProject(UUID userId, ProjectCreateRequest request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    public ProjectDetailResponse getProject(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        Project ownedProject = project;
        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(ownedProject));

        return projectResponseAssembler.toProjectDetail(project, projectView);
    }

    public List<ProjectTimelineEventResponse> getTimeline(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        List<ProjectEvent> events = projectEventRepository.findByProjectIdOrderByCreatedAtDesc(project.getProjectId());
        return projectResponseAssembler.toTimelineResponses(events);
    }

    @Transactional
    public ProjectDetailResponse cancelProject(UUID projectId, UUID userId) {
        lifecycleFence.lockActive(userId);
        Project project = projectRetentionGuard.requireOwnedAndAccessibleForUpdate(projectId, userId);
        if (project == null) {
            project = projectRepository.findByIdForUpdate(projectId)
                    .filter(candidate -> userId.equals(candidate.getUserId()))
                    .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
        }
        Project ownedProject = project;
        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(ownedProject));

        if (project.getStatus() == com.java.bukae.project.entity.ProjectStatus.CANCELLED) {
            return projectResponseAssembler.toProjectDetail(project, projectView);
        }

        if (project.getStatus() == com.java.bukae.project.entity.ProjectStatus.COMPLETED
                || project.getStatus() == com.java.bukae.project.entity.ProjectStatus.FAILED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 종료된 프로젝트는 취소할 수 없습니다.");
        }

        temporalWorkflowGateway.cancelProject(projectId);

        failActiveOperations(project, userId);

        project.markCancelled("사용자가 프로젝트를 취소했습니다.");
        projectRepository.save(project);

        projectView.syncFromProject(project);
        projectView.clearFailure();
        projectView.updateSummaries(null, null, "프로젝트가 취소되었습니다. 새 project를 시작할 수 있습니다.");
        projectViewRepository.save(projectView);

        projectEventRepository.save(ProjectEvent.create(
                projectId,
                ProjectEventType.PROJECT_CANCELLED,
                "프로젝트가 취소되었습니다.",
                Map.of(
                        "cancelledBy", userId.toString(),
                        "currentStep", project.getCurrentStep().name()
                )
        ));
        productEventRecorder.recordProjectEvent(
                "project:cancelled",
                userId,
                projectId,
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().canonicalName() : null,
                Map.of("status", project.getStatus().name())
        );

        log.info("프로젝트 취소 완료: user_id={}, project_id={}", userId, projectId);

        return projectResponseAssembler.toProjectDetail(project, projectView);
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRetentionGuard.requireOwnedAndAccessible(projectId, userId);
        if (project != null) {
            return project;
        }
        return projectRepository.findById(projectId)
                .filter(candidate -> userId.equals(candidate.getUserId()))
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));
    }

    private void failActiveOperations(Project project, UUID userId) {
        UUID projectId = project.getProjectId();
        generationRequestRepository.findLatestByProjectIdForUpdate(projectId)
                .filter(request -> request.getStatus() != GenerationStatus.COMPLETED
                        && request.getStatus() != GenerationStatus.FAILED
                        && request.getStatus() != GenerationStatus.CANCELLED)
                .ifPresent(request -> {
                    request.updateStatus(GenerationStatus.CANCELLED);
                    planAccessService.fail(userId, request.getGenerationRequestId());
                });
        planningSessionRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(session -> session.getStatus() != PlanningStatus.APPROVED
                        && session.getStatus() != PlanningStatus.READY_FOR_APPROVAL
                        && session.getStatus() != PlanningStatus.FAILED
                        && session.getStatus() != PlanningStatus.CANCELLED)
                .ifPresent(session -> {
                    session.updateStatus(PlanningStatus.CANCELLED);
                    planAccessService.fail(userId, session.getPlanningSessionId());
                });
        referenceTemplatePreparationRepository.findTopByProjectIdOrderByCreatedAtDesc(projectId)
                .filter(preparation -> preparation.getStatus() == ReferenceTemplatePreparationStatus.QUEUED
                        || preparation.getStatus() == ReferenceTemplatePreparationStatus.PREPARING)
                .ifPresent(preparation -> {
                    preparation.markFailed("PROJECT_CANCELLED", "프로젝트가 취소되었습니다.");
                    planAccessService.fail(userId, preparation.getPreparationId());
                });
        planAccessService.fail(userId, projectId);
    }

}
