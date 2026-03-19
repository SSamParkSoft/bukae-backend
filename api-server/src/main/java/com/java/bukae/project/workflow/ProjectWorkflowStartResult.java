package com.java.bukae.project.workflow;

public record ProjectWorkflowStartResult(
        String workflowId,
        String runId,
        boolean started
) {
    public static ProjectWorkflowStartResult started(String workflowId, String runId) {
        return new ProjectWorkflowStartResult(workflowId, runId, true);
    }

    public static ProjectWorkflowStartResult skipped() {
        return new ProjectWorkflowStartResult(null, null, false);
    }
}
