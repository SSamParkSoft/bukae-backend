package com.java.bukae.project.entity;

import jakarta.persistence.Column;
import jakarta.persistence.EmbeddedId;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.util.UUID;

@Entity
@Table(name = "common_reference_analysis_lineage", indexes = {
        @Index(name = "idx_common_reference_lineage_leaf", columnList = "leaf_source_id")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class CommonReferenceAnalysisLineage {

    @EmbeddedId
    private CommonReferenceAnalysisLineageId id;

    @Column(name = "leaf_source_id", nullable = false, columnDefinition = "uuid")
    private UUID leafSourceId;

    @Enumerated(EnumType.STRING)
    @Column(name = "selected_item_type", nullable = false, length = 20)
    private HistoryItemType selectedItemType;

    @Column(name = "selected_item_id", nullable = false, columnDefinition = "uuid")
    private UUID selectedItemId;

    public static CommonReferenceAnalysisLineage of(
            UUID commonAnalysisId,
            int ordinal,
            UUID leafSourceId,
            HistoryItemType selectedItemType,
            UUID selectedItemId
    ) {
        return CommonReferenceAnalysisLineage.builder()
                .id(new CommonReferenceAnalysisLineageId(commonAnalysisId, ordinal))
                .leafSourceId(leafSourceId)
                .selectedItemType(selectedItemType)
                .selectedItemId(selectedItemId)
                .build();
    }
}
