package com.java.bukae.project.workflow.cleanup;

import com.java.bukae.project.entity.ReferenceGuideGenerationOperationStatus;

import java.util.List;
import java.util.UUID;

record StaleWorkflowCleanupManifest(List<Target> targets, List<WorkflowTarget> workflows) {
    record Target(
            UUID operationId,
            UUID userId,
            UUID projectId,
            UUID referenceAnalysisId,
            ReferenceGuideGenerationOperationStatus expectedStatus,
            UUID generationRequestId,
            UUID creditEventId,
            UUID startOutboxId,
            UUID requestGenerationOutboxId
    ) { }

    record WorkflowTarget(String workflowId, String runId, String workflowType, String taskQueue) { }
}
