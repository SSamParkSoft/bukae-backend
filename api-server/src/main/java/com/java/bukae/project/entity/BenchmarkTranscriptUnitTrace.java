package com.java.bukae.project.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Access;
import jakarta.persistence.AccessType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.util.List;
import java.util.Map;
import java.util.UUID;

@Entity
@Table(
        name = "benchmark_transcript_unit_traces",
        indexes = {
                @Index(name = "idx_benchmark_transcript_traces_project_id", columnList = "project_id"),
                @Index(name = "idx_benchmark_transcript_traces_submission_id", columnList = "benchmark_submission_id")
        },
        uniqueConstraints = {
                @UniqueConstraint(
                        name = "uk_benchmark_transcript_traces_analysis_id",
                        columnNames = "benchmark_analysis_id"
                )
        }
)
@Access(AccessType.FIELD)
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class BenchmarkTranscriptUnitTrace extends BaseTimeEntity {

    @Id
    @Column(name = "benchmark_transcript_unit_trace_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkTranscriptUnitTraceId;

    @Column(name = "benchmark_analysis_id", nullable = false, columnDefinition = "uuid")
    private UUID benchmarkAnalysisId;

    @Column(name = "project_id", nullable = false, columnDefinition = "uuid")
    private UUID projectId;

    @Column(name = "benchmark_submission_id", columnDefinition = "uuid")
    private UUID benchmarkSubmissionId;

    @Column(name = "trace_version", length = 80)
    private String traceVersion;

    @Column(name = "route", length = 80)
    private String route;

    @Column(name = "primary_field", length = 40)
    private String primaryField;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "raw_units", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> rawUnits;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "sentence_units", nullable = false, columnDefinition = "jsonb")
    private Map<String, Object> sentenceUnits;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "scene_assignments", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> sceneAssignments;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "unassigned_sentences", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> unassignedSentences;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "retry_inputs", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> retryInputs;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(name = "retry_outputs", nullable = false, columnDefinition = "jsonb")
    private List<Map<String, Object>> retryOutputs;
}
