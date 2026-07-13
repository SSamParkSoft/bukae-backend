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
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "benchmark_analyses", indexes = {
        @Index(name = "idx_benchmark_analyses_project_id", columnList = "project_id"),
        @Index(name = "idx_benchmark_analyses_status", columnList = "status"),
        @Index(name = "idx_benchmark_analyses_video_type_guess", columnList = "video_type_guess"),
        @Index(name = "idx_benchmark_analyses_analysis_version", columnList = "analysis_version")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BenchmarkAnalysis extends BaseTimeEntity {

    @Id
    @Column(name = "benchmark_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "benchmark_submission_id", columnDefinition = "uuid")
    private UUID benchmarkSubmissionId;

    @Column(name = "benchmark_asset_id", columnDefinition = "uuid")
    private UUID benchmarkAssetId;

    @Column(name = "analysis_version", nullable = false, length = 100)
    private String analysisVersion;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BenchmarkAnalysisStatus status;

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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "benchmark_profile", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> benchmarkProfile;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "benchmark_dna", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> benchmarkDna;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "risk_report", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> riskReport;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "analysis_raw_payload", columnDefinition = "jsonb")
    private Map<String, Object> analysisRawPayload;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;
}
