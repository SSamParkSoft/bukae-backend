package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "projects", indexes = {
        @Index(name = "idx_projects_user_id", columnList = "user_id"),
        @Index(name = "idx_projects_status", columnList = "status"),
        @Index(name = "idx_projects_active_workflow_id", columnList = "active_workflow_id")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class Project extends BaseTimeEntity {

    @Id
    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ProjectStatus status;

    @Enumerated(EnumType.STRING)
    @Column(name = "current_step", nullable = false, length = 50)
    private ProjectCurrentStep currentStep;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private ContentCategory category;

    @Column(length = 200)
    private String title;

    @Column(name = "benchmark_url", columnDefinition = "TEXT")
    private String benchmarkUrl;

    @Column(name = "active_brief_version_id", columnDefinition = "uuid")
    private UUID activeBriefVersionId;

    @Column(name = "active_workflow_id", length = 100)
    private String activeWorkflowId;

    @Column(name = "active_run_id", length = 100)
    private String activeRunId;

    @Column(name = "last_error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "last_error_message", columnDefinition = "TEXT")
    private String lastErrorMessage;

    public static Project create(UUID userId, String title) {
        return Project.builder()
                .projectId(UUID.randomUUID())
                .userId(userId)
                .status(ProjectStatus.CREATED)
                .currentStep(ProjectCurrentStep.PROJECT_CREATED)
                .title(title)
                .build();
    }

    public void updateStatus(ProjectStatus status, ProjectCurrentStep currentStep) {
        this.status = status;
        this.currentStep = currentStep;
        if (status != ProjectStatus.FAILED && status != ProjectStatus.CANCELLED) {
            this.lastErrorCode = null;
            this.lastErrorMessage = null;
        }
    }

    public void updateCategory(ContentCategory category) {
        this.category = category;
    }

    public void updateTitle(String title) {
        this.title = title;
    }

    public void cacheBenchmarkUrl(String benchmarkUrl) {
        this.benchmarkUrl = benchmarkUrl;
    }

    public void updateWorkflowBinding(String activeWorkflowId, String activeRunId) {
        this.activeWorkflowId = activeWorkflowId;
        this.activeRunId = activeRunId;
    }

    public void updateWorkflowBindingPreservingRunId(String activeWorkflowId, String activeRunId) {
        this.activeWorkflowId = activeWorkflowId;
        if (activeRunId != null && !activeRunId.isBlank()) {
            this.activeRunId = activeRunId;
        }
    }

    public void updateActiveBriefVersion(UUID activeBriefVersionId) {
        this.activeBriefVersionId = activeBriefVersionId;
    }

    public void markFailed(String errorCode, String errorMessage) {
        this.status = ProjectStatus.FAILED;
        this.lastErrorCode = errorCode;
        this.lastErrorMessage = errorMessage;
    }

    public void markCancelled(String reason) {
        this.status = ProjectStatus.CANCELLED;
        this.lastErrorCode = "PROJECT_CANCELLED";
        this.lastErrorMessage = reason;
    }
}
