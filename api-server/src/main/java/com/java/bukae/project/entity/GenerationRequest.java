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
@Table(name = "generation_requests", indexes = {
        @Index(name = "idx_generation_requests_project_id", columnList = "project_id"),
        @Index(name = "idx_generation_requests_brief_version_id", columnList = "brief_version_id"),
        @Index(name = "idx_generation_requests_status", columnList = "status"),
        @Index(name = "idx_generation_requests_created_at", columnList = "created_at")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class GenerationRequest extends BaseTimeEntity {

    @Id
    @Column(name = "generation_request_id", nullable = false, columnDefinition = "uuid")
    private UUID generationRequestId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "brief_version_id", nullable = false, columnDefinition = "uuid")
    private UUID briefVersionId;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 50)
    private GenerationStatus status;

    @Column(name = "generation_mode", nullable = false, length = 50)
    private String generationMode;

    @Column(name = "variant_count", nullable = false)
    private Integer variantCount;

    @Column(name = "prompt_bundle_version", length = 100)
    private String promptBundleVersion;

    @Column(name = "model_route_version", length = 100)
    private String modelRouteVersion;

    @Enumerated(EnumType.STRING)
    @Column(name = "selected_creation_mode", length = 50)
    private SelectedCreationMode selectedCreationMode;

    @Column(name = "benchmark_analysis_id", columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @Column(name = "reference_analysis_id", columnDefinition = "uuid")
    private UUID referenceAnalysisId;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform_type", length = 20)
    private ProjectPlatformType platformType;

    @Column(name = "reference_template_preparation_id", columnDefinition = "uuid")
    private UUID referenceTemplatePreparationId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "reference_template_payload", columnDefinition = "jsonb")
    private Map<String, Object> referenceTemplatePayload;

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

    public static GenerationRequest create(
            UUID projectId,
            UUID briefVersionId,
            String generationMode,
            int variantCount,
            String promptBundleVersion,
            String modelRouteVersion
    ) {
        return create(
                projectId,
                briefVersionId,
                generationMode,
                variantCount,
                promptBundleVersion,
                modelRouteVersion,
                SelectedCreationMode.STANDARD,
                null,
                null,
                null,
                null
        );
    }

    public static GenerationRequest create(
            UUID projectId,
            UUID briefVersionId,
            String generationMode,
            int variantCount,
            String promptBundleVersion,
            String modelRouteVersion,
            SelectedCreationMode selectedCreationMode,
            UUID benchmarkAnalysisId,
            ProjectPlatformType platformType,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
        return GenerationRequest.builder()
                .generationRequestId(UUID.randomUUID())
                .projectId(projectId)
                .briefVersionId(briefVersionId)
                .status(GenerationStatus.QUEUED)
                .generationMode(generationMode)
                .variantCount(variantCount)
                .promptBundleVersion(promptBundleVersion)
                .modelRouteVersion(modelRouteVersion)
                .selectedCreationMode(SelectedCreationMode.defaultIfNull(selectedCreationMode))
                .benchmarkAnalysisId(benchmarkAnalysisId)
                .referenceAnalysisId(null)
                .platformType(platformType)
                .referenceTemplatePreparationId(referenceTemplatePreparationId)
                .referenceTemplatePayload(referenceTemplatePayload)
                .startedAt(LocalDateTime.now())
                .build();
    }

    public static GenerationRequest create(
            UUID projectId,
            UUID briefVersionId,
            String generationMode,
            int variantCount,
            String promptBundleVersion,
            String modelRouteVersion,
            SelectedCreationMode selectedCreationMode,
            UUID benchmarkAnalysisId,
            UUID referenceTemplatePreparationId,
            Map<String, Object> referenceTemplatePayload
    ) {
        return create(
                projectId, briefVersionId, generationMode, variantCount,
                promptBundleVersion, modelRouteVersion, selectedCreationMode,
                benchmarkAnalysisId, null,
                referenceTemplatePreparationId, referenceTemplatePayload
        );
    }

    public static GenerationRequest createReferenceGuide(
            UUID projectId,
            UUID briefVersionId,
            Map<String, Object> referenceTemplatePayload
    ) {
        return GenerationRequest.builder()
                .generationRequestId(UUID.randomUUID())
                .projectId(projectId)
                .briefVersionId(briefVersionId)
                .status(GenerationStatus.QUEUED)
                .generationMode("single")
                .variantCount(1)
                .promptBundleVersion("reference-template.v1")
                .modelRouteVersion("template.route.v1")
                .selectedCreationMode(SelectedCreationMode.REFERENCE_TEMPLATE)
                .benchmarkAnalysisId(null)
                .referenceAnalysisId(null)
                .platformType(null)
                .referenceTemplatePreparationId(null)
                .referenceTemplatePayload(referenceTemplatePayload)
                .startedAt(LocalDateTime.now())
                .build();
    }

    public void linkReferenceAnalysis(UUID referenceAnalysisId) {
        this.referenceAnalysisId = referenceAnalysisId;
    }

    public void updateStatus(GenerationStatus status) {
        this.status = status;
        if (status == GenerationStatus.COMPLETED) {
            this.completedAt = LocalDateTime.now();
            this.failedAt = null;
            this.lastErrorCode = null;
            this.lastErrorMessage = null;
        }
    }

    public void markCompleted(java.time.LocalDateTime completedAt) {
        if (completedAt == null) {
            throw new IllegalArgumentException("generation completedAt이 필요합니다.");
        }
        this.status = GenerationStatus.COMPLETED;
        this.completedAt = completedAt;
        this.failedAt = null;
        this.lastErrorCode = null;
        this.lastErrorMessage = null;
    }

    public void markFailed(String errorCode, String errorMessage) {
        this.status = GenerationStatus.FAILED;
        this.failedAt = LocalDateTime.now();
        this.lastErrorCode = errorCode;
        this.lastErrorMessage = errorMessage;
    }
}
