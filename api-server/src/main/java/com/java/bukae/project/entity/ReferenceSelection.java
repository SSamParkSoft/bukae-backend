package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "reference_selections", indexes = {
        @Index(name = "idx_reference_selections_project_id", columnList = "project_id"),
        @Index(name = "idx_reference_selections_analysis_id", columnList = "benchmark_analysis_id")
})
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class ReferenceSelection extends BaseTimeEntity {

    @Id
    @Column(name = "reference_selection_id", nullable = false, columnDefinition = "uuid")
    private UUID referenceSelectionId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "benchmark_analysis_id", columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "selected_dimensions", nullable = false, columnDefinition = "jsonb")
    private List<String> selectedDimensions;

    @Column(name = "selection_notes", columnDefinition = "TEXT")
    private String selectionNotes;

    public static ReferenceSelection create(
            UUID projectId,
            UUID benchmarkAnalysisId,
            List<String> selectedDimensions,
            String selectionNotes
    ) {
        return ReferenceSelection.builder()
                .referenceSelectionId(UUID.randomUUID())
                .projectId(projectId)
                .benchmarkAnalysisId(benchmarkAnalysisId)
                .selectedDimensions(selectedDimensions)
                .selectionNotes(selectionNotes)
                .build();
    }
}
