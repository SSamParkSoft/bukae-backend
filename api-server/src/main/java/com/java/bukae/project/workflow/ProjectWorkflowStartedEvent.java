package com.java.bukae.project.workflow;

import java.util.UUID;

public record ProjectWorkflowStartedEvent(UUID projectId, String workflowId, String runId) {
}
