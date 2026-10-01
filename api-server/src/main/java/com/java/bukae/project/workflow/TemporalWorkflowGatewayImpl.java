package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;

import com.java.bukae.common.constants.MdcConstants;
import com.java.bukae.common.logging.MdcScope;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowStub;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;

import java.util.Map;
import java.util.UUID;

@Slf4j
@RequiredArgsConstructor
public class TemporalWorkflowGatewayImpl implements TemporalWorkflowGateway {

    private final WorkflowClient workflowClient;
    private final TemporalWorkflowProperties properties;

    @Override
    public ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void submitIntake(ProjectWorkflowSubmitIntakeSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void approveBrief(ProjectWorkflowApproveBriefSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void requestReferenceTemplatePreparation(ProjectWorkflowPrepareReferenceTemplateSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        throw new BusinessException(ErrorCode.PROJECT_EXECUTION_RETIRED);
    }

    @Override
    public void cancelProject(UUID projectId) {
        String workflowId = properties.buildProjectWorkflowId(projectId.toString());
        try (MdcScope ignored = MdcScope.putAll(Map.of(
                MdcConstants.PROJECT_ID, projectId,
                MdcConstants.WORKFLOW_ID, workflowId,
                MdcConstants.OPERATION, "cancelProject"
        ))) {
            ProjectWorkflow workflow = workflowClient.newWorkflowStub(ProjectWorkflow.class, workflowId);
            WorkflowStub.fromTyped(workflow).cancel();
            log.info("Temporal project workflow 취소 요청: workflow_id={}, project_id={}", workflowId, projectId);
        } catch (RuntimeException exception) {
            log.warn("Temporal project workflow 취소 요청 실패: workflow_id={}, project_id={}", workflowId, projectId, exception);
        }
    }

}
