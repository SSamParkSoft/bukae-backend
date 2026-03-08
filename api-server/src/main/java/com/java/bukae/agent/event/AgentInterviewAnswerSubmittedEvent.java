package com.java.bukae.agent.event;

import java.util.UUID;

public record AgentInterviewAnswerSubmittedEvent(
        UUID jobId,
        String answer
) {
}
