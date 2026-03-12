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

@Entity
@Table(name = "agent_eval_cases", indexes = {
        @Index(name = "idx_agent_eval_cases_case_key", columnList = "caseKey", unique = true)
})
@Getter
@Builder
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@AllArgsConstructor(access = AccessLevel.PRIVATE)
public class AgentEvalCase extends BaseTimeEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(nullable = false, length = 100, unique = true)
    private String caseKey;

    @Column(nullable = false, length = 200)
    private String title;

    @Column(nullable = false, length = 100)
    private String targetMetric;

    @Column(nullable = false)
    private double thresholdValue;

    @Column(nullable = false, length = 20)
    private String comparisonOperator;

    @Column(nullable = false)
    @Builder.Default
    private boolean active = true;

    @Column(columnDefinition = "TEXT")
    private String notes;

    public static AgentEvalCase acceptance(
            String caseKey,
            String title,
            String targetMetric,
            double thresholdValue,
            String comparisonOperator,
            String notes
    ) {
        return AgentEvalCase.builder()
                .caseKey(caseKey)
                .title(title)
                .targetMetric(targetMetric)
                .thresholdValue(thresholdValue)
                .comparisonOperator(comparisonOperator)
                .active(true)
                .notes(notes)
                .build();
    }
}
