package com.java.bukae.project.entity;

import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;
import java.util.UUID;

@Entity
@Table(name = "project_views")
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ProjectView {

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

    @Column(length = 200)
    private String title;

    @Enumerated(EnumType.STRING)
    @Column(length = 50)
    private ContentCategory category;

    @Column(name = "benchmark_url", columnDefinition = "TEXT")
    private String benchmarkUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "brief_status", length = 50)
    private BriefStatus briefStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "generation_status", length = 50)
    private GenerationStatus generationStatus;

    @Column(name = "last_summary", columnDefinition = "TEXT")
    private String lastSummary;

    @Column(name = "last_failure_category", length = 100)
    private String lastFailureCategory;

    @Column(name = "last_failure_summary", columnDefinition = "TEXT")
    private String lastFailureSummary;

    @Column(name = "last_failure_retryable")
    private Boolean lastFailureRetryable;

    @Column(name = "last_failure_suggested_action", columnDefinition = "TEXT")
    private String lastFailureSuggestedAction;

    @Column(name = "last_failure_source", length = 100)
    private String lastFailureSource;

    @Column(name = "last_failure_occurred_at")
    private LocalDateTime lastFailureOccurredAt;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static ProjectView from(Project project) {
        return ProjectView.builder()
                .projectId(project.getProjectId())
                .userId(project.getUserId())
                .status(project.getStatus())
                .currentStep(project.getCurrentStep())
                .title(project.getTitle())
                .category(project.getCategory())
                .benchmarkUrl(project.getBenchmarkUrl())
                .build();
    }

    public void syncFromProject(Project project) {
        this.userId = project.getUserId();
        this.status = project.getStatus();
        this.currentStep = project.getCurrentStep();
        this.title = project.getTitle();
        this.category = project.getCategory();
        this.benchmarkUrl = project.getBenchmarkUrl();
    }

    public void updateSummaries(BriefStatus briefStatus, GenerationStatus generationStatus, String lastSummary) {
        if (briefStatus != null) {
            this.briefStatus = briefStatus;
        }
        if (generationStatus != null) {
            this.generationStatus = generationStatus;
        }
        this.lastSummary = lastSummary;
    }

    public void clearFailure() {
        this.lastFailureCategory = null;
        this.lastFailureSummary = null;
        this.lastFailureRetryable = null;
        this.lastFailureSuggestedAction = null;
        this.lastFailureSource = null;
        this.lastFailureOccurredAt = null;
    }

    public void updateFailure(
            String category,
            String summary,
            Boolean retryable,
            String suggestedAction,
            String source,
            LocalDateTime occurredAt
    ) {
        this.lastFailureCategory = category;
        this.lastFailureSummary = summary;
        this.lastFailureRetryable = retryable;
        this.lastFailureSuggestedAction = suggestedAction;
        this.lastFailureSource = source;
        this.lastFailureOccurredAt = occurredAt;
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
