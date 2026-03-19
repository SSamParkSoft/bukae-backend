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

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
