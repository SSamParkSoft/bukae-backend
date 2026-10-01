package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowPrepareReferenceTemplateSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class NoopTemporalWorkflowGateway implements TemporalWorkflowGateway {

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
    public void cancelProject(java.util.UUID projectId) {
        // No Temporal client: allow local terminal cancellation cleanup.
    }

}
