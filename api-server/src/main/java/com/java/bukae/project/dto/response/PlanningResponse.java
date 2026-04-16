package com.java.bukae.project.dto.response;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record PlanningResponse(
        UUID projectId,
        UUID planningSessionId,
        String planningStatus,
        String planningMode,
        String latestSummary,
        List<Map<String, Object>> candidateAngles,
        List<Map<String, Object>> decisionCards,
        List<Map<String, Object>> clarifyingQuestions,
        Map<String, Object> canonicalSlotState,
        Map<String, Object> planningArtifacts,
        Map<String, Object> planningSurface,
        Map<String, Object> evaluationTrace,
        Map<String, Object> latencyTrace,
        List<PlanningMessageResponse> messages,
        boolean readyForApproval,
        FailureSurfaceResponse failure,
        String projectStatus,
        String currentStep
) {
}
