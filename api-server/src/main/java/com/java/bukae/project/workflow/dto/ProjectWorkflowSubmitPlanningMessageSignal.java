package com.java.bukae.project.workflow.dto;

import java.util.Map;
import java.util.UUID;

public record ProjectWorkflowSubmitPlanningMessageSignal(
        UUID projectId,
        UUID planningSessionId,
        UUID attemptId,
        String messageType,
        String message,
        Map<String, Object> payload
) {
}
