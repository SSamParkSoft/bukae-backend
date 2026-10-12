package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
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

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Entity
@DynamicUpdate
@Table(name = "common_reference_analyses", indexes = {
        @Index(name = "idx_common_reference_analyses_user_created", columnList = "user_id, created_at"),
        @Index(name = "uk_common_reference_analyses_idempotency", columnList = "user_id, idempotency_key", unique = true)
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CommonReferenceAnalysis extends BaseTimeEntity {

    public static final String CONTRACT_VERSION_V3 = "reference-common.v3";
    public static final String CONTRACT_VERSION_IDEATION_V1 = "reference-ideation.v1";

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(name = "common_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID commonAnalysisId;

    @Column(name = "user_id", nullable = false, columnDefinition = "uuid")
    private UUID userId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "source_ids", nullable = false, columnDefinition = "jsonb")
    private List<UUID> sourceIds;

    @Column(length = 200)
    private String title;

    @Column(columnDefinition = "text")
    private String memo;

    @Column(name = "categories_customized", nullable = false)
    @Builder.Default
    private boolean categoriesCustomized = false;

    @ManyToMany
    @JoinTable(
            name = "common_reference_analysis_categories",
            joinColumns = @JoinColumn(name = "common_analysis_id"),
            inverseJoinColumns = @JoinColumn(name = "category_id")
    )
    @Builder.Default
    private Set<ReferenceCategory> categories = new LinkedHashSet<>();

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 30)
    @Builder.Default
    private CommonReferenceAnalysisStatus status = CommonReferenceAnalysisStatus.QUEUED;

    @Enumerated(EnumType.STRING)
    @Column(length = 40)
    private ReferenceFailure failure;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "result_payload", columnDefinition = "jsonb")
    private Map<String, Object> resultPayload;

    /** Durable public-contract admission marker. NULL is retained legacy/unknown data. */
    @Column(name = "contract_version", length = 64)
    @Builder.Default
    private String contractVersion = CONTRACT_VERSION_V3;

    @Column(name = "idempotency_key", nullable = false, length = 128)
    private String idempotencyKey;

    @Enumerated(EnumType.STRING)
    @Column(name = "history_visibility", nullable = false, length = 10)
    @Builder.Default
    private HistoryVisibility historyVisibility = HistoryVisibility.VISIBLE;

    public static CommonReferenceAnalysis create(
            UUID userId,
            List<UUID> sourceIds,
            String title,
            String idempotencyKey
    ) {
        return CommonReferenceAnalysis.builder()
                .userId(userId)
                .sourceIds(List.copyOf(sourceIds))
                .title(title)
                .idempotencyKey(idempotencyKey)
                .contractVersion(CONTRACT_VERSION_V3)
                .build();
    }

    public static CommonReferenceAnalysis createReferenceIdeation(
            UUID userId, List<UUID> sourceIds, String idempotencyKey
    ) {
        return CommonReferenceAnalysis.builder()
                .userId(userId)
                .sourceIds(List.copyOf(sourceIds))
                .idempotencyKey(idempotencyKey)
                .contractVersion(CONTRACT_VERSION_IDEATION_V1)
                .build();
    }

    public void complete(Map<String, Object> resultPayload) {
        this.resultPayload = resultPayload;
        this.status = CommonReferenceAnalysisStatus.COMPLETED;
        this.failure = null;
    }

    public void markAnalyzing() {
        if (status == CommonReferenceAnalysisStatus.QUEUED) {
            status = CommonReferenceAnalysisStatus.ANALYZING;
            failure = null;
        }
    }

    public void markPersisting() {
        if (status == CommonReferenceAnalysisStatus.ANALYZING) {
            status = CommonReferenceAnalysisStatus.PERSISTING;
        }
    }

    public void fail(ReferenceFailure failure) {
        this.status = CommonReferenceAnalysisStatus.FAILED;
        this.failure = failure;
    }

    public void expire() {
        this.status = CommonReferenceAnalysisStatus.EXPIRED;
        this.failure = ReferenceFailure.EXPIRED;
    }

    public void updateTitle(String title) {
        this.title = title;
    }

    public void updateMemo(String memo) {
        this.memo = memo;
    }

    public void replaceCategories(Set<ReferenceCategory> categories) {
        this.categories.clear();
        this.categories.addAll(categories);
        this.categoriesCustomized = true;
    }

    public void updateHistoryVisibility(HistoryVisibility visibility) {
        this.historyVisibility = java.util.Objects.requireNonNull(visibility, "history visibility가 필요합니다.");
    }

}
