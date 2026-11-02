package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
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
import org.hibernate.annotations.DynamicUpdate;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.time.LocalDateTime;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@DynamicUpdate
@Table(name = "reference_analyses", indexes = {
        @Index(name = "idx_reference_analyses_user_created", columnList = "user_id, created_at"),
        @Index(name = "idx_reference_analyses_status", columnList = "status"),
        @Index(name = "uk_reference_analyses_idempotency", columnList = "user_id, idempotency_key", unique = true)
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceAnalysis extends BaseTimeEntity {

    public static final String CONTRACT_VERSION_V3 = "reference_analysis.v3";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "reference_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID referenceAnalysisId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @Column(name = "source_id", nullable = false, unique = true, columnDefinition = "uuid")
    private UUID sourceId;

    @Column(name = "source_url", nullable = false, columnDefinition = "text")
    private String sourceUrl;

    @Column(nullable = false, length = 20)
    private String platform;

    @Column(name = "platform_video_id", nullable = false, length = 200)
    private String platformVideoId;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "text")
    private String memo;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private ReferenceAnalysisStatus status = ReferenceAnalysisStatus.QUEUED;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ReferenceFailure failure;

    @Column(name = "duration_sec", precision = 8, scale = 3)
    private BigDecimal durationSec;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_payload", columnDefinition = "jsonb")
    private Map<String, Object> resultPayload;

    // Source/provider facts stay separate from the canonical AI analysis result.
    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_metadata", columnDefinition = "jsonb")
    private Map<String, Object> sourceMetadata;

    /** Durable public-contract admission marker. NULL is retained legacy/unknown data. */
    @Column(name = "contract_version", length = 64)
    @Builder.Default
    private String contractVersion = CONTRACT_VERSION_V3;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "timecodes", columnDefinition = "jsonb")
    private List<Map<String, Object>> timecodes;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    /** Original admission only: editable metadata must never change replay identity. NULL retains legacy key-only replay. */
    @Column(name = "admission_fingerprint", length = 67, updatable = false)
    private String admissionFingerprint;

    @Enumerated(EnumType.STRING)
    @Column(name = "cleanup_status", nullable = false, length = 30)
    @Builder.Default
    private ReferenceCleanupStatus cleanupStatus = ReferenceCleanupStatus.NOT_APPLICABLE;

    @Column(name = "work_file_id", length = 200)
    private String workFileId;

    @Column(name = "work_file_path", columnDefinition = "text")
    private String workFilePath;

    @Column(name = "persistence_ack_id", columnDefinition = "uuid")
    private UUID persistenceAckId;

    @Column(name = "thumbnail_storage_key", columnDefinition = "text")
    private String thumbnailStorageKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin_type", nullable = false, length = 30)
    @Builder.Default
    private ReferenceAnalysisOriginType originType = ReferenceAnalysisOriginType.REFERENCE;

    @Column(name = "origin_project_id", columnDefinition = "uuid")
    private UUID originProjectId;

    @Column(name = "origin_benchmark_analysis_id", columnDefinition = "uuid")
    private UUID originBenchmarkAnalysisId;

    @Enumerated(EnumType.STRING)
    @Column(name = "history_visibility", nullable = false, length = 10)
    @Builder.Default
    private HistoryVisibility historyVisibility = HistoryVisibility.VISIBLE;

    @Column(name = "cleanup_deadline_at")
    private LocalDateTime cleanupDeadlineAt;

    @Column(name = "cleanup_idempotency_key", length = 300)
    private String cleanupIdempotencyKey;

    @Column(name = "cleanup_recorded_at")
    private LocalDateTime cleanupRecordedAt;

    @Column(name = "cleanup_attempt", nullable = false)
    @Builder.Default
    private int cleanupAttempt = 0;

    @Column(name = "cleanup_deleted_at")
    private LocalDateTime cleanupDeletedAt;

    @Column(name = "cleanup_error", columnDefinition = "text")
    private String cleanupError;

    @ManyToMany(fetch = FetchType.LAZY)
    @JoinTable(
            name = "reference_analysis_categories",
            joinColumns = @JoinColumn(name = "reference_analysis_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Builder.Default
    private Set<ReferenceCategory> categories = new LinkedHashSet<>();

    public static ReferenceAnalysis create(
            UUID userId,
            UUID sourceId,
            String sourceUrl,
            String platform,
            String platformVideoId,
            String title,
            String memo,
            String idempotencyKey,
            Set<ReferenceCategory> categories
    ) {
        return create(userId, sourceId, sourceUrl, platform, platformVideoId, title, memo,
                idempotencyKey, categories, null);
    }

    /** Stores the admission identity once, separately from later metadata edits. */
    public static ReferenceAnalysis create(
            UUID userId, UUID sourceId, String sourceUrl, String platform, String platformVideoId,
            String title, String memo, String idempotencyKey, Set<ReferenceCategory> categories,
            String admissionFingerprint
    ) {
        ReferenceAnalysis analysis = ReferenceAnalysis.builder()
                .userId(userId)
                .sourceId(sourceId)
                .sourceUrl(sourceUrl)
                .platform(platform)
                .platformVideoId(platformVideoId)
                .title(title)
                .memo(memo)
                .idempotencyKey(idempotencyKey)
                .admissionFingerprint(admissionFingerprint)
                .contractVersion(CONTRACT_VERSION_V3)
                .categories(new LinkedHashSet<>(categories))
                .build();
        return analysis;
    }

    public void markMetadataPending() {
        if (this.status == ReferenceAnalysisStatus.QUEUED) {
            this.status = ReferenceAnalysisStatus.METADATA_PENDING;
            this.failure = null;
        }
    }

    public void authorizeMetadata(BigDecimal durationSec, List<Map<String, Object>> timecodes) {
        this.durationSec = durationSec;
        this.timecodes = timecodes != null ? new ArrayList<>(timecodes) : List.of();
        this.status = ReferenceAnalysisStatus.ANALYZING;
        this.failure = null;
    }

    public void authorizeMetadata(double durationSec, List<Map<String, Object>> timecodes) {
        authorizeMetadata(BigDecimal.valueOf(durationSec), timecodes);
    }

    public void attachSourceMetadata(Map<String, Object> sourceMetadata) {
        this.sourceMetadata = sourceMetadata;
    }

    public void markPersisting() {
        this.status = ReferenceAnalysisStatus.PERSISTING;
    }

    public void complete(Map<String, Object> resultPayload) {
        this.resultPayload = resultPayload;
        this.status = ReferenceAnalysisStatus.COMPLETED;
        this.failure = null;
    }

    public void complete(Map<String, Object> resultPayload, UUID persistenceAckId) {
        this.persistenceAckId = persistenceAckId;
        complete(resultPayload);
    }

    public void updateTitle(String title) {
        this.title = title;
    }

    public void fillTitleFromSourceText(String sourceText) {
        if ((title != null && !title.isBlank()) || sourceText == null) {
            return;
        }
        sourceText.lines().map(String::strip).filter(line -> !line.isBlank()).findFirst()
                .ifPresent(line -> {
                    int end = Math.min(200, line.length());
                    if (end < line.length() && Character.isHighSurrogate(line.charAt(end - 1))
                            && Character.isLowSurrogate(line.charAt(end))) {
                        end--;
                    }
                    this.title = line.substring(0, end);
                });
    }

    public void updateMemo(String memo) {
        this.memo = memo;
    }

    public void replaceCategories(Set<ReferenceCategory> categories) {
        this.categories.clear();
        this.categories.addAll(categories);
    }

    public void updateHistoryVisibility(HistoryVisibility visibility) {
        this.historyVisibility = java.util.Objects.requireNonNull(visibility, "history visibility가 필요합니다.");
    }

    public void attachThumbnailStorageKey(String thumbnailStorageKey) {
        if (thumbnailStorageKey == null || thumbnailStorageKey.isBlank()) {
            return;
        }
        if (this.thumbnailStorageKey == null) {
            this.thumbnailStorageKey = thumbnailStorageKey;
        }
    }

    public void fail(ReferenceFailure failure) {
        this.status = ReferenceAnalysisStatus.FAILED;
        this.failure = failure;
    }

    public void expire() {
        this.status = ReferenceAnalysisStatus.EXPIRED;
        this.failure = ReferenceFailure.EXPIRED;
    }

    public boolean isTerminal() {
        return status == ReferenceAnalysisStatus.COMPLETED
                || status == ReferenceAnalysisStatus.FAILED
                || status == ReferenceAnalysisStatus.EXPIRED;
    }

    public void prepareCleanup(
            ReferenceCleanupStatus status,
            String workFileId,
            String workFilePath,
            UUID persistenceAckId,
            LocalDateTime deadlineAt,
            int attempt
    ) {
        this.cleanupStatus = status;
        this.workFileId = workFileId;
        this.workFilePath = workFilePath;
        this.persistenceAckId = persistenceAckId;
        this.cleanupDeadlineAt = deadlineAt;
        this.cleanupAttempt = attempt;
    }

    public void recordCleanup(
            ReferenceCleanupStatus status,
            String idempotencyKey,
            LocalDateTime recordedAt,
            LocalDateTime deletedAt,
            int attempt,
            String error
    ) {
        this.cleanupStatus = status;
        this.cleanupIdempotencyKey = idempotencyKey;
        this.cleanupRecordedAt = recordedAt;
        this.cleanupAttempt = attempt;
        this.cleanupDeletedAt = deletedAt;
        this.cleanupError = error;
    }
}
