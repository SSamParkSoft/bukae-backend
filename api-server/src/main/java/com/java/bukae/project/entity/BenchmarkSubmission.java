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

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "requested_reference_points", columnDefinition = "jsonb")
    private List<String> requestedReferencePoints;

    @Column(name = "submitted_at", nullable = false)
    private LocalDateTime submittedAt;

    public static BenchmarkSubmission create(
            UUID projectId,
            String sourceUrl,
            String normalizedSourceUrl,
            BenchmarkPlatformType platformType,
            List<String> requestedReferencePoints
    ) {
        return BenchmarkSubmission.builder()
                .benchmarkSubmissionId(UUID.randomUUID())
                .projectId(projectId)
                .sourceUrl(sourceUrl)
                .normalizedSourceUrl(normalizedSourceUrl)
                .platformType(platformType)
                .status(BenchmarkSubmissionStatus.ANALYZING)
                .requestedReferencePoints(requestedReferencePoints)
                .submittedAt(LocalDateTime.now())
                .build();
    }

    public void updateStatus(BenchmarkSubmissionStatus status) {
        this.status = status;
    }
}
