package com.java.bukae.project.workflow.common;

import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.entity.CommonReferenceAnalysis;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.WorkflowIdReusePolicy;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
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
        if (request == null || !CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(request.get("contractVersion"))) {
            throw new IllegalArgumentException("legacy common reference workflow is retired");
        }
        WorkflowClient client = workflowClientProvider.getIfAvailable();
        if (client == null) throw new IllegalStateException("Temporal client is not available");
        WorkflowOptions.Builder options = WorkflowOptions.newBuilder()
                .setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                .setWorkflowId(workflowId).setWorkflowRunTimeout(Duration.ofHours(24))
                .setWorkflowIdReusePolicy(WorkflowIdReusePolicy.WORKFLOW_ID_REUSE_POLICY_REJECT_DUPLICATE);
        CommonReferenceAnalysisWorkflow workflow = client.newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class, options.build());
        WorkflowExecution execution;
        try {
            execution = WorkflowClient.start(workflow::run, request);
        } catch (WorkflowExecutionAlreadyStarted alreadyStarted) {
            execution = alreadyStarted.getExecution();
        }
        if (execution == null || !workflowId.equals(execution.getWorkflowId()) || execution.getRunId().isBlank()) {
            throw new IllegalStateException("Temporal start did not confirm the workflow run identity");
        }
        return ProjectWorkflowStartResult.started(workflowId, execution.getRunId());
    }
}
