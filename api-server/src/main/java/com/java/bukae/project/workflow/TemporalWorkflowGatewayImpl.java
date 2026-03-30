package com.java.bukae.project.workflow;

import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSelectCategorySignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitReferenceSelectionSignal;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.UUID;

@Slf4j
@RequiredArgsConstructor
public class TemporalWorkflowGatewayImpl implements TemporalWorkflowGateway {

    private final WorkflowClient workflowClient;
    private final TemporalWorkflowProperties properties;

    @Override
    public ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request) {
        String workflowId = properties.buildProjectWorkflowId(request.projectId().toString());
        WorkflowOptions options = WorkflowOptions.newBuilder()
                .setTaskQueue(properties.getProjectTaskQueue())
                .setWorkflowId(workflowId)
                .build();

        ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, options);
        WorkflowClient.start(workflow::run, request);

        WorkflowExecution execution = WorkflowStub.fromTyped(workflow).getExecution();
        String runId = execution != null ? execution.getRunId() : null;

        log.info("Temporal project workflow 시작: workflow_id={}, run_id={}, project_id={}",
                workflowId, runId, request.projectId());

        return ProjectWorkflowStartResult.started(workflowId, runId);
    }

    @Override
    public void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request) {
        signalWorkflow(request.projectId()).submitBenchmark(request);
    }

    @Override
    public void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request) {
        signalWorkflow(request.projectId()).submitReferenceSelection(request);
    }

    @Override
    public void selectCategory(ProjectWorkflowSelectCategorySignal request) {
        signalWorkflow(request.projectId()).selectCategory(request);
    }

    @Override
    public void submitIntake(ProjectWorkflowSubmitIntakeSignal request) {
        signalWorkflow(request.projectId()).submitIntake(request);
    }

    @Override
    public void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request) {
        signalWorkflow(request.projectId()).submitPlanningMessage(request);
    }

    @Override
    public void approveBrief(ProjectWorkflowApproveBriefSignal request) {
        signalWorkflow(request.projectId()).approveBrief(request);
    }

    @Override
    public void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request) {
        signalWorkflow(request.projectId()).requestBriefRevision(request);
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        signalWorkflow(request.projectId()).requestGeneration(request);
    }

    @Override
    public void cancelProject(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        try {
            ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, workflowId);
            WorkflowStub.fromTyped(workflow).cancel();
            log.info("Temporal project workflow 취소 요청: workflow_id={}, project_id={}", workflowId, projectId);
        } catch (RuntimeException exception) {
            log.warn("Temporal project workflow 취소 요청 실패: workflow_id={}, project_id={}", workflowId, projectId, exception);
        }
    }

    private ProjectWorkflow signalWorkflow(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        return workflowClient.newWorkflowStub(ProjectWorkflow.class, workflowId);
    }
}
