package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowSubmitPlanningMessageSignal(
        UUID projectId,
        UUID planningSessionId,
        String messageType,
        String message
) {
}
