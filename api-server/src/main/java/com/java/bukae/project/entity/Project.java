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
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.UUID;

@Entity
@Table(name = "projects", indexes = {
        @Index(name = "idx_projects_user_id", columnList = "user_id"),
        @Index(name = "idx_projects_status", columnList = "status"),
        @Index(name = "idx_projects_active_workflow_id", columnList = "active_workflow_id"),
        @Index(name = "idx_projects_retention_expiry", columnList = "retention_status, retention_expires_at")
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

    @Column(columnDefinition = "text")
    private String memo;

    @ManyToMany
    @JoinTable(
            name = "project_reference_categories",
            joinColumns = @JoinColumn(name = "project_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Builder.Default
    private Set<ReferenceCategory> referenceCategories = new LinkedHashSet<>();

    @Column(name = "benchmark_url", columnDefinition = "TEXT")
    private String benchmarkUrl;

    @Enumerated(EnumType.STRING)
    @Column(name = "platform_type", length = 20)
    private ProjectPlatformType platformType;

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

    @Column(name = "retention_analysis_id", columnDefinition = "uuid")
    private UUID retentionAnalysisId;

    @Column(name = "retention_source_generation_request_id", columnDefinition = "uuid")
    private UUID retentionSourceGenerationRequestId;

    @Enumerated(EnumType.STRING)
    @Column(name = "retention_platform_type", length = 20)
    private ProjectPlatformType retentionPlatformType;

    @Enumerated(EnumType.STRING)
    @Column(name = "retention_plan", length = 20)
    private ProjectRetentionPlan retentionPlan;

    @Column(name = "retention_started_at")
    private java.time.LocalDateTime retentionStartedAt;

    @Column(name = "retention_expires_at")
    private java.time.LocalDateTime retentionExpiresAt;

    @Enumerated(EnumType.STRING)
    @Column(name = "retention_status", length = 30)
    private ProjectRetentionStatus retentionStatus;

    @Column(name = "retention_display_main_text", columnDefinition = "text")
    private String retentionDisplayMainText;

    @Column(name = "retention_display_thumbnail_storage_key", columnDefinition = "text")
    private String retentionDisplayThumbnailStorageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "history_visibility", nullable = false, length = 10)
    @Builder.Default
    private HistoryVisibility historyVisibility = HistoryVisibility.VISIBLE;

    @Column(name = "purged_at")
    private java.time.LocalDateTime purgedAt;

    @Column(name = "retention_purge_claim_token", columnDefinition = "uuid")
    private UUID retentionPurgeClaimToken;

    @Column(name = "retention_purge_claimed_at")
    private java.time.LocalDateTime retentionPurgeClaimedAt;

    @Column(name = "retention_purge_attempts", nullable = false, columnDefinition = "integer default 0")
    @Builder.Default
    private int retentionPurgeAttempts = 0;

    @Column(name = "retention_purge_next_attempt_at")
    private java.time.LocalDateTime retentionPurgeNextAttemptAt;

    @Column(name = "retention_purge_last_error", length = 120)
    private String retentionPurgeLastError;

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

    public void updateMemo(String memo) {
        this.memo = memo;
    }

    public void replaceReferenceCategories(Set<ReferenceCategory> categories) {
        this.referenceCategories.clear();
        this.referenceCategories.addAll(categories);
    }

    public void updateHistoryVisibility(HistoryVisibility visibility) {
        this.historyVisibility = java.util.Objects.requireNonNull(visibility, "history visibility가 필요합니다.");
    }

    public void cacheBenchmarkUrl(String benchmarkUrl) {
        this.benchmarkUrl = benchmarkUrl;
    }

    public void capturePlatformSnapshot(ProjectPlatformType platformType) {
        if (platformType == null) {
            throw new IllegalArgumentException("platform snapshot이 필요합니다.");
        }
        if (this.platformType != null && this.platformType != platformType) {
            throw new IllegalStateException("project platform snapshot은 변경할 수 없습니다.");
        }
        this.platformType = platformType;
    }

    public void captureRetentionSnapshot(
            UUID sourceGenerationRequestId,
            ProjectPlatformType platformType,
            UUID analysisId,
            ProjectRetentionPlan plan,
            java.time.LocalDateTime startedAt,
            java.time.LocalDateTime expiresAt
    ) {
        if (sourceGenerationRequestId == null || platformType == null || plan == null || startedAt == null || expiresAt == null
                || !expiresAt.isAfter(startedAt)) {
            throw new IllegalArgumentException("완전한 retention snapshot이 필요합니다.");
        }
        if (retentionSourceGenerationRequestId != null) {
            if (retentionSourceGenerationRequestId.equals(sourceGenerationRequestId)
                    && retentionPlatformType == platformType
                    && java.util.Objects.equals(retentionAnalysisId, analysisId)
                    && retentionPlan == plan
                    && startedAt.equals(retentionStartedAt)
                    && expiresAt.equals(retentionExpiresAt)) {
                return;
            }
            throw new IllegalStateException("retention snapshot은 변경할 수 없습니다.");
        }
        retentionSourceGenerationRequestId = sourceGenerationRequestId;
        retentionPlatformType = platformType;
        retentionAnalysisId = analysisId;
        retentionPlan = plan;
        retentionStartedAt = startedAt;
        retentionExpiresAt = expiresAt;
        retentionStatus = ProjectRetentionStatus.ACTIVE;
    }

    public void captureLegacyRetentionSnapshot(
            UUID sourceGenerationRequestId,
            java.time.LocalDateTime generationCompletedAt
    ) {
        if (sourceGenerationRequestId == null || generationCompletedAt == null) {
            throw new IllegalArgumentException("legacy retention snapshot source와 completedAt이 필요합니다.");
        }
        if (retentionSourceGenerationRequestId != null) {
            if (retentionSourceGenerationRequestId.equals(sourceGenerationRequestId)
                    && retentionStatus == ProjectRetentionStatus.LEGACY_EXEMPT
                    && generationCompletedAt.equals(retentionStartedAt)) {
                return;
            }
            throw new IllegalStateException("retention snapshot은 변경할 수 없습니다.");
        }
        retentionSourceGenerationRequestId = sourceGenerationRequestId;
        retentionPlatformType = null;
        retentionAnalysisId = null;
        retentionPlan = null;
        retentionStartedAt = generationCompletedAt;
        retentionExpiresAt = null;
        retentionStatus = ProjectRetentionStatus.LEGACY_EXEMPT;
    }

    public void claimRetentionPurge(UUID claimToken, java.time.LocalDateTime claimedAt) {
        if (claimToken == null || claimedAt == null) {
            throw new IllegalArgumentException("purge claim token과 시각이 필요합니다.");
        }
        retentionStatus = ProjectRetentionStatus.PURGING;
        retentionPurgeClaimToken = claimToken;
        retentionPurgeClaimedAt = claimedAt;
        retentionPurgeAttempts = Math.min(10, retentionPurgeAttempts + 1);
        retentionPurgeNextAttemptAt = null;
        retentionPurgeLastError = null;
    }

    public void captureRetentionDisplaySnapshot(String mainText, String thumbnailStorageKey) {
        if (retentionDisplayMainText == null && mainText != null && !mainText.isBlank()) {
            retentionDisplayMainText = mainText;
        }
        if (retentionDisplayThumbnailStorageKey == null
                && thumbnailStorageKey != null
                && !thumbnailStorageKey.isBlank()) {
            retentionDisplayThumbnailStorageKey = thumbnailStorageKey;
        }
    }

    public boolean ownsRetentionPurgeClaim(UUID claimToken) {
        return retentionStatus == ProjectRetentionStatus.PURGING
                && retentionPurgeClaimToken != null
                && retentionPurgeClaimToken.equals(claimToken);
    }

    public void markRetentionPurgeFailed(
            java.time.LocalDateTime nextAttemptAt,
            String lastError
    ) {
        retentionStatus = ProjectRetentionStatus.PURGE_FAILED;
        retentionPurgeClaimToken = null;
        retentionPurgeClaimedAt = null;
        retentionPurgeNextAttemptAt = nextAttemptAt;
        retentionPurgeLastError = lastError;
    }

    public void redactAsPurged(java.time.LocalDateTime purgedAt) {
        if (purgedAt == null) {
            throw new IllegalArgumentException("purgedAt이 필요합니다.");
        }
        retentionStatus = ProjectRetentionStatus.PURGED;
        retentionAnalysisId = null;
        retentionDisplayMainText = null;
        retentionDisplayThumbnailStorageKey = null;
        this.purgedAt = purgedAt;
        title = null;
        benchmarkUrl = null;
        category = null;
        activeBriefVersionId = null;
        activeWorkflowId = null;
        activeRunId = null;
        lastErrorCode = null;
        lastErrorMessage = null;
        currentStep = ProjectCurrentStep.RESULT;
        retentionPurgeClaimToken = null;
        retentionPurgeClaimedAt = null;
        retentionPurgeNextAttemptAt = null;
        retentionPurgeLastError = null;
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
