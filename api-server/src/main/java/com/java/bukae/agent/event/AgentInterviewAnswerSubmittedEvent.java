package com.java.bukae.agent.event;

import java.util.Map;
import java.util.UUID;

public record AgentInterviewAnswerSubmittedEvent(
        UUID jobId,
        String answer,
        long stateVersion,
        long commandVersion,
        String workflowVersion,
        String triggerType,
        Map<String, Object> stateSnapshot
) {
}
