package com.java.bukae.project.dto.internal.request;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PlanningResultUpsertRequest(
        UUID planningSessionId,
        UUID attemptId,
        String planningMode,
        String planningStatus,
        String latestSummary,
        List<Map<String, Object>> candidateAngles,
        List<Map<String, Object>> decisionCards,
        List<Map<String, Object>> clarifyingQuestions,
        Map<String, Object> canonicalSlotState,
        Map<String, Object> planningArtifacts,
        String briefTitle,
        Map<String, Object> projectBrief,
        Map<String, Object> adaptationRules,
        Map<String, Object> riskReport,
        String planningSummary,
        boolean readyForApproval,
        String sourceType,
        String assistantMessage
) {
    public PlanningResultUpsertRequest(
            UUID planningSessionId,
            String planningMode,
            String planningStatus,
            String latestSummary,
            List<Map<String, Object>> candidateAngles,
            List<Map<String, Object>> decisionCards,
            List<Map<String, Object>> clarifyingQuestions,
            Map<String, Object> canonicalSlotState,
            Map<String, Object> planningArtifacts,
            String briefTitle,
            Map<String, Object> projectBrief,
            Map<String, Object> adaptationRules,
            Map<String, Object> riskReport,
            String planningSummary,
            boolean readyForApproval,
            String sourceType,
            String assistantMessage
    ) {
        this(
                planningSessionId,
                null,
                planningMode,
                planningStatus,
                latestSummary,
                candidateAngles,
                decisionCards,
                clarifyingQuestions,
                canonicalSlotState,
                planningArtifacts,
                briefTitle,
                projectBrief,
                adaptationRules,
                riskReport,
                planningSummary,
                readyForApproval,
                sourceType,
                assistantMessage
        );
    }
}
