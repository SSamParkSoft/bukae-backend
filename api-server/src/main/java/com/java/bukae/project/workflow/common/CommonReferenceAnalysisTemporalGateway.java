package com.java.bukae.project.workflow.common;

import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;

@Component
@RequiredArgsConstructor
public class CommonReferenceAnalysisTemporalGateway {
    private final ObjectProvider<WorkflowClient> workflowClientProvider;

    public ProjectWorkflowStartResult startWorkflow(Map<String, Object> request, String workflowId) {
        WorkflowClient client = workflowClientProvider.getIfAvailable();
        if (client == null) throw new IllegalStateException("Temporal client is not available");
        CommonReferenceAnalysisWorkflow workflow = client.newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                        .setWorkflowId(workflowId).setWorkflowRunTimeout(Duration.ofHours(24)).build());
        try {
            WorkflowClient.start(workflow::run, request);
        } catch (WorkflowExecutionAlreadyStarted alreadyStarted) {
            return ProjectWorkflowStartResult.started(workflowId, null);
        }
        var execution = WorkflowStub.fromTyped(workflow).getExecution();
        return ProjectWorkflowStartResult.started(workflowId, execution == null ? null : execution.getRunId());
    }
}
