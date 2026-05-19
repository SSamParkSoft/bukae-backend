package com.java.bukae.monitoring.service;

import com.java.bukae.monitoring.dto.response.AdminFailureInvestigationResponse;
import com.java.bukae.project.entity.Project;
import com.java.bukae.project.repository.ProjectRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
public class AdminFailureInvestigationService {

    private final UserRepository userRepository;
    private final ProjectRepository projectRepository;
    private final MonitoringGrafanaLinkBuilder grafanaLinkBuilder;

    @Transactional(readOnly = true)
    public AdminFailureInvestigationResponse investigateByEmail(String email) {
        if (!StringUtils.hasText(email)) {
            throw new IllegalArgumentException("email is required");
        }
        User user = userRepository.findByEmail(email.trim())
                .orElseThrow(() -> new IllegalArgumentException("user not found: " + email));
        List<Project> projects = projectRepository.findTop20ByUserIdOrderByUpdatedAtDesc(user.getId());
        return new AdminFailureInvestigationResponse(
                new AdminFailureInvestigationResponse.UserSummary(
                        user.getId(),
                        user.getEmail(),
                        user.getName(),
                        user.getStatus().name()
                ),
                projects.stream()
                        .map(project -> toProjectSummary(user, project))
                        .toList()
        );
    }

    private AdminFailureInvestigationResponse.ProjectSummary toProjectSummary(User user, Project project) {
        return new AdminFailureInvestigationResponse.ProjectSummary(
                project.getProjectId(),
                project.getStatus().name(),
                project.getCurrentStep().name(),
                project.getCategory() != null ? project.getCategory().name() : null,
                project.getTitle(),
                project.getBenchmarkUrl(),
                project.getActiveWorkflowId(),
                project.getActiveRunId(),
                project.getLastErrorCode(),
                project.getLastErrorMessage(),
                project.getCreatedAt(),
                project.getUpdatedAt(),
                grafanaLinks(user, project)
        );
    }

    private Map<String, String> grafanaLinks(User user, Project project) {
        Map<String, String> links = new LinkedHashMap<>();
        links.put("byEmail", uri(Map.of("email", user.getEmail())));
        links.put("byProject", uri(Map.of("project_id", project.getProjectId().toString())));
        if (StringUtils.hasText(project.getActiveWorkflowId())) {
            links.put("byWorkflow", uri(Map.of(
                    "project_id", project.getProjectId().toString(),
                    "workflow_id", project.getActiveWorkflowId()
            )));
        }
        if (StringUtils.hasText(project.getActiveRunId())) {
            links.put("byRun", uri(Map.of(
                    "project_id", project.getProjectId().toString(),
                    "run_id", project.getActiveRunId()
            )));
        }
        if (StringUtils.hasText(project.getLastErrorCode())) {
            links.put("byFailureCategory", uri(Map.of(
                    "project_id", project.getProjectId().toString(),
                    "failure_category", project.getLastErrorCode()
            )));
        }
        return links;
    }

    private String uri(Map<String, String> variables) {
        URI uri = grafanaLinkBuilder.failureInvestigationDashboardUri(variables);
        return uri.toString();
    }
}
