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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "benchmark_analysis_views")
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BenchmarkAnalysisView {

    @Id
    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "benchmark_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @Enumerated(EnumType.STRING)
    @Column(name = "video_type_guess", length = 50)
    private ContentCategory videoTypeGuess;

    @Column(name = "hook_summary", columnDefinition = "TEXT")
    private String hookSummary;

    @Column(name = "edit_pace", columnDefinition = "TEXT")
    private String editPace;

    @Column(name = "subtitle_style_summary", columnDefinition = "TEXT")
    private String subtitleStyleSummary;

    @Column(name = "narration_style_summary", columnDefinition = "TEXT")
    private String narrationStyleSummary;

    @Column(name = "persuasion_structure_summary", columnDefinition = "TEXT")
    private String persuasionStructureSummary;

    @Column(name = "target_audience_guess", columnDefinition = "TEXT")
    private String targetAudienceGuess;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "adaptable_elements", columnDefinition = "jsonb")
    private List<String> adaptableElements;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "do_not_copy_elements", columnDefinition = "jsonb")
    private List<String> doNotCopyElements;

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt;

    public static BenchmarkAnalysisView create(UUID projectId) {
        return BenchmarkAnalysisView.builder()
                .projectId(projectId)
                .build();
    }

    public void update(BenchmarkAnalysis analysis) {
        this.benchmarkAnalysisId = analysis.getBenchmarkAnalysisId();
        this.videoTypeGuess = analysis.getVideoTypeGuess();
        this.hookSummary = analysis.getHookSummary();
        this.editPace = analysis.getEditPace();
        this.subtitleStyleSummary = analysis.getSubtitleStyleSummary();
        this.narrationStyleSummary = analysis.getNarrationStyleSummary();
        this.persuasionStructureSummary = analysis.getPersuasionStructureSummary();
        this.targetAudienceGuess = analysis.getTargetAudienceGuess();
        this.adaptableElements = analysis.getAdaptableElements();
        this.doNotCopyElements = analysis.getDoNotCopyElements();
    }

    @PrePersist
    @PreUpdate
    void touch() {
        this.updatedAt = LocalDateTime.now();
    }
}
