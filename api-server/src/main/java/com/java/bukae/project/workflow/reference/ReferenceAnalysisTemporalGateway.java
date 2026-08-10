package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.workflow.ProjectWorkflowStartResult;
import com.java.bukae.project.workflow.TemporalWorkflowProperties;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowExecutionAlreadyStarted;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;

@Slf4j
@Component
@RequiredArgsConstructor
public class ReferenceAnalysisTemporalGateway {

    private final ObjectProvider<WorkflowClient> workflowClientProvider;
    private final TemporalWorkflowProperties properties;

    public ProjectWorkflowStartResult startWorkflow(ReferenceAnalysisPipelineRequest request) {
        WorkflowClient workflowClient = workflowClientProvider.getIfAvailable();
        if (workflowClient == null) {
            throw new IllegalStateException("Temporal client is not available");
        }
        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(properties.getReferenceIntelligenceLifecycleTaskQueue())
                .setWorkflowId(request.workflowId())
                .setWorkflowRunTimeout(Duration.ofHours(24))
                .build();
        ReferenceAnalysisPipelineWorkflow workflow = workflowClient.newWorkflowStub(
                ReferenceAnalysisPipelineWorkflow.class, options);
        try {
            WorkflowClient.start(workflow::run, request);
        } catch (WorkflowExecutionAlreadyStarted alreadyStarted) {
            log.info("Reference workflow already started: workflow_id={}", request.workflowId());
            return ProjectWorkflowStartResult.started(request.workflowId(), null);
        }
        var execution = WorkflowStub.fromTyped(workflow).getExecution();
        String runId = execution != null ? execution.getRunId() : null;
        return ProjectWorkflowStartResult.started(request.workflowId(), runId);
    }
}
