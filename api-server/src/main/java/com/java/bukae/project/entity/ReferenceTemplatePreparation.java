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
import java.util.Map;
import java.util.UUID;

@Entity
@Table(name = "reference_template_preparations", indexes = {
        @Index(name = "idx_ref_template_preps_project_id", columnList = "project_id"),
        @Index(name = "idx_ref_template_preps_benchmark_analysis_id", columnList = "benchmark_analysis_id"),
        @Index(name = "idx_ref_template_preps_status", columnList = "status"),
        @Index(name = "idx_ref_template_preps_created_at", columnList = "created_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceTemplatePreparation extends BaseTimeEntity {

    @Id
    @Column(name = "preparation_id", nullable = false, columnDefinition = "uuid")
    private UUID preparationId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "benchmark_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private ReferenceTemplatePreparationStatus status;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "request_payload", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> requestPayload;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_payload", columnDefinition = "jsonb")
    private Map<String, Object> resultPayload;

    @Column(name = "started_at")
    private LocalDateTime startedAt;

    @Column(name = "completed_at")
    private LocalDateTime completedAt;

    @Column(name = "failed_at")
    private LocalDateTime failedAt;

    @Column(name = "last_error_code", length = 100)
    private String lastErrorCode;

    @Column(name = "last_error_message", columnDefinition = "TEXT")
    private String lastErrorMessage;

    public static ReferenceTemplatePreparation create(
            UUID projectId,
            UUID benchmarkAnalysisId,
            Map<String, Object> requestPayload
    ) {
        return ReferenceTemplatePreparation.builder()
                .preparationId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkAnalysisId(benchmarkAnalysisId)
                .status(ReferenceTemplatePreparationStatus.QUEUED)
                .requestPayload(requestPayload != null ? requestPayload : Map.of())
                .startedAt(LocalDateTime.now())
                .build();
    }

    public void markPreparing() {
        this.status = ReferenceTemplatePreparationStatus.PREPARING;
        this.startedAt = this.startedAt != null ? this.startedAt : LocalDateTime.now();
        this.failedAt = null;
        this.lastErrorCode = null;
        this.lastErrorMessage = null;
    }

    public void complete(Map<String, Object> resultPayload) {
        this.status = ReferenceTemplatePreparationStatus.COMPLETED;
        this.resultPayload = resultPayload != null ? resultPayload : Map.of();
        this.completedAt = LocalDateTime.now();
        this.failedAt = null;
        this.lastErrorCode = null;
        this.lastErrorMessage = null;
    }

    public void markFailed(String errorCode, String errorMessage) {
        this.status = ReferenceTemplatePreparationStatus.FAILED;
        this.failedAt = LocalDateTime.now();
        this.lastErrorCode = errorCode;
        this.lastErrorMessage = errorMessage;
    }
}
