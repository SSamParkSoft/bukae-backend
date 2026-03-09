package com.java.bukae.agent.event;

import java.util.Map;
import java.util.UUID;

public record AgentInterviewAnswerSubmittedEvent(
        UUID jobId,
        String answer,
        long stateVersion,
        String workflowVersion,
        Map<String, Object> stateSnapshot
) {
}
