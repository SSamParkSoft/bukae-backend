package com.java.bukae.project.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.dto.request.ProjectCreateRequest;
import com.java.bukae.project.dto.response.ProjectDetailResponse;
import com.java.bukae.project.dto.response.ProjectTimelineEventResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.entity.ProjectEvent;
import com.java.bukae.project.entity.ProjectEventType;
import com.java.bukae.project.entity.ProjectView;
import com.java.bukae.project.repository.ProjectEventRepository;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.project.repository.ProjectViewRepository;
import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.TemporalWorkflowGateway;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ProjectService {

    private final ProjectRepository projectRepository;
    private final ProjectViewRepository projectViewRepository;
    private final ProjectEventRepository projectEventRepository;
    private final TemporalWorkflowGateway temporalWorkflowGateway;

    @Transactional
    public ProjectDetailResponse createProject(UUID userId, ProjectCreateRequest request) {
        String title = resolveTitle(request);

        Project project = projectRepository.save(Project.create(userId, title));

        // 초기 단계에서는 별도 consumer 없이 서비스 레이어에서 projection을 즉시 동기화한다.
        ProjectView projectView = ProjectView.from(project);
        projectViewRepository.save(projectView);

        ProjectWorkflowStartResult workflowStartResult = temporalWorkflowGateway.startProjectWorkflow(
                new ProjectWorkflowStartRequest(
                        project.getProjectId(),
                        userId,
                        title,
                        trimToNull(request.memo()),
                        trimToNull(request.testLabel())
                )
        );

        if (workflowStartResult.started()) {
            project.updateWorkflowBinding(workflowStartResult.workflowId(), workflowStartResult.runId());
        }

        projectEventRepository.save(ProjectEvent.create(
                project.getProjectId(),
                ProjectEventType.PROJECT_CREATED,
                "프로젝트가 생성되었습니다.",
                buildCreatePayload(request, title, workflowStartResult)
        ));

        log.info("프로젝트 생성 완료: user_id={}, project_id={}, status={}",
                userId, project.getProjectId(), project.getStatus());

        return ProjectDetailResponse.from(project, projectView);
    }

    public ProjectDetailResponse getProject(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));

        return ProjectDetailResponse.from(project, projectView);
    }

    public List<ProjectTimelineEventResponse> getTimeline(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        return projectEventRepository.findByProjectIdOrderByCreatedAtDesc(project.getProjectId())
                .stream()
                .map(ProjectTimelineEventResponse::from)
                .toList();
    }

    @Transactional
    public ProjectDetailResponse cancelProject(UUID projectId, UUID userId) {
        Project project = findOwnedProjectOrThrow(projectId, userId);
        ProjectView projectView = projectViewRepository.findById(projectId)
                .orElseGet(() -> ProjectView.from(project));

        if (project.getStatus() == com.java.bukae.project.entity.ProjectStatus.CANCELLED) {
            return ProjectDetailResponse.from(project, projectView);
        }

        if (project.getStatus() == com.java.bukae.project.entity.ProjectStatus.COMPLETED
                || project.getStatus() == com.java.bukae.project.entity.ProjectStatus.FAILED) {
            throw new BusinessException(ErrorCode.INVALID_INPUT_VALUE, "이미 종료된 프로젝트는 취소할 수 없습니다.");
        }

        temporalWorkflowGateway.cancelProject(projectId);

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

        log.info("프로젝트 취소 완료: user_id={}, project_id={}", userId, projectId);

        return ProjectDetailResponse.from(project, projectView);
    }

    private Project findOwnedProjectOrThrow(UUID projectId, UUID userId) {
        Project project = projectRepository.findById(projectId)
                .orElseThrow(() -> new BusinessException(ErrorCode.NOT_FOUND, "프로젝트를 찾을 수 없습니다."));

        if (!project.getUserId().equals(userId)) {
            log.warn("프로젝트 접근 차단: project_id={}, requester={}, owner={}",
                    projectId, userId, project.getUserId());
            throw new BusinessException(ErrorCode.ACCESS_DENIED, "해당 프로젝트에 접근할 권한이 없습니다.");
        }

        return project;
    }

    private String resolveTitle(ProjectCreateRequest request) {
        if (hasText(request.title())) {
            return request.title().trim();
        }
        if (hasText(request.testLabel())) {
            return request.testLabel().trim();
        }
        return "새 프로젝트";
    }

    private Map<String, Object> buildCreatePayload(
            ProjectCreateRequest request,
            String resolvedTitle,
            ProjectWorkflowStartResult workflowStartResult
    ) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("title", resolvedTitle);

        if (hasText(request.memo())) {
            payload.put("memo", request.memo().trim());
        }
        if (hasText(request.testLabel())) {
            payload.put("testLabel", request.testLabel().trim());
        }
        if (workflowStartResult.started()) {
            payload.put("activeWorkflowId", workflowStartResult.workflowId());
            payload.put("activeRunId", workflowStartResult.runId());
        }

        return payload;
    }

    private String trimToNull(String value) {
        return hasText(value) ? value.trim() : null;
    }

    private boolean hasText(String value) {
        return value != null && !value.isBlank();
    }
}
