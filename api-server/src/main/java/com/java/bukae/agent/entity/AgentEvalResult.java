package com.java.bukae.agent.entity;

import com.java.bukae.common.BaseTimeEntity;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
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

import java.util.HashMap;
import java.util.Map;

@Entity
@Table(name = "agent_eval_results", indexes = {
        @Index(name = "idx_agent_eval_results_case_id", columnList = "caseId"),
        @Index(name = "idx_agent_eval_results_metric_name", columnList = "metricName")
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentEvalResult extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    private Long caseId;

    @Column(nullable = false, length = 100)
    private String metricName;

    @Column(nullable = false)
    private double metricValue;

    @Column(nullable = false, length = 20)
    private String metricUnit;

    @Column(nullable = false)
    private boolean passed;

    @Column(nullable = false)
    private long sampleSize;

    @JdbcTypeCode(SqlTypes.JSON)
    @Column(columnDefinition = "jsonb")
    @Builder.Default
    private Map<String, Object> summaryData = new HashMap<>();

    public static AgentEvalResult record(
            AgentEvalCase evalCase,
            String metricName,
            double metricValue,
            String metricUnit,
            boolean passed,
            long sampleSize,
            Map<String, Object> summaryData
    ) {
        return AgentEvalResult.builder()
                .caseId(evalCase != null ? evalCase.getId() : null)
                .metricName(metricName)
                .metricValue(metricValue)
                .metricUnit(metricUnit)
                .passed(passed)
                .sampleSize(sampleSize)
                .summaryData(summaryData == null ? new HashMap<>() : new HashMap<>(summaryData))
                .build();
    }
}
