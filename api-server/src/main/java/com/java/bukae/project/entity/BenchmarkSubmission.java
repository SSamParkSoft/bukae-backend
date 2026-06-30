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
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "benchmark_submissions", indexes = {
        @Index(name = "idx_benchmark_submissions_project_id", columnList = "project_id"),
        @Index(name = "idx_benchmark_submissions_status", columnList = "status"),
        @Index(name = "idx_benchmark_submissions_platform_type", columnList = "platform_type")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BenchmarkSubmission extends BaseTimeEntity {
    public static final int BENCHMARK_PROGRESS_STAGE_TOTAL = 16;

    @Id
    @Column(name = "benchmark_submission_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkSubmissionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "source_url", nullable = false, columnDefinition = "TEXT")
    private String sourceUrl;

    @Column(name = "normalized_source_url", columnDefinition = "TEXT")
    private String normalizedSourceUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform_type", length = 50)
    private BenchmarkPlatformType platformType;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private BenchmarkSubmissionStatus status;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "progress_detail", columnDefinition = "jsonb")
    private Map<String, Object> progressDetail;

    @Column(name = "failure_category", length = 100)
    private String failureCategory;

    @Column(name = "failure_summary", columnDefinition = "TEXT")
    private String failureSummary;

    @Column(name = "source_duration_sec")
    private Double sourceDurationSec;

    @Column(name = "credit_tier", length = 50)
    private String creditTier;

    @Column(name = "analysis_credit_cost")
    private Long analysisCreditCost;

    public static BenchmarkSubmission create(
            UUID projectId,
            String sourceUrl,
            String normalizedSourceUrl,
            BenchmarkPlatformType platformType
    ) {
        return BenchmarkSubmission.builder()
                .benchmarkSubmissionId(UUID.randomUUID())
                .projectId(projectId)
                .sourceUrl(sourceUrl)
                .normalizedSourceUrl(normalizedSourceUrl)
                .platformType(platformType)
                .status(BenchmarkSubmissionStatus.ANALYZING)
                .submittedAt(LocalDateTime.now())
                .progressDetail(initialProgressDetail())
                .build();
    }

    public void updateStatus(BenchmarkSubmissionStatus status) {
        this.status = status;
    }

    public void updateProgress(Map<String, Object> progressDetail) {
        this.progressDetail = progressDetail == null ? Map.of() : new LinkedHashMap<>(progressDetail);
    }

    public void markFailed(String failureCategory, String failureSummary, Map<String, Object> progressDetail) {
        this.status = BenchmarkSubmissionStatus.FAILED;
        this.failureCategory = failureCategory;
        this.failureSummary = failureSummary;
        updateProgress(progressDetail);
    }

    public void updateCreditSettlement(Double sourceDurationSec, String creditTier, Long analysisCreditCost) {
        this.sourceDurationSec = sourceDurationSec;
        this.creditTier = creditTier;
        this.analysisCreditCost = analysisCreditCost;
    }

    private static Map<String, Object> initialProgressDetail() {
        Map<String, Object> progress = new LinkedHashMap<>();
        progress.put("stage", "queued");
        progress.put("stageLabel", "벤치마크 분석을 준비하고 있습니다.");
        progress.put("stageIndex", 0);
        progress.put("stageTotal", BENCHMARK_PROGRESS_STAGE_TOTAL);
        progress.put("percent", 0);
        progress.put("startedAt", LocalDateTime.now().toString());
        progress.put("updatedAt", LocalDateTime.now().toString());
        return progress;
    }
}
