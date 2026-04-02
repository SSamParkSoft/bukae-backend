package com.java.bukae.project.workflow;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.project.workflow.dto.ProjectWorkflowApproveBriefSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowCreateGenerationSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowRequestBriefRevisionSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSelectCategorySignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowStartRequest;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitBenchmarkSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitIntakeSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitPlanningMessageSignal;
import com.java.bukae.project.workflow.dto.ProjectWorkflowSubmitReferenceSelectionSignal;
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class NoopTemporalWorkflowGateway implements TemporalWorkflowGateway {

    @Override
    public ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request) {
        throw disabledRuntime("startProjectWorkflow", request.projectId());
    }

    @Override
    public void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request) {
        throw disabledRuntime("submitBenchmark", request.projectId());
    }

    @Override
    public void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request) {
        throw disabledRuntime("submitReferenceSelection", request.projectId());
    }

    @Override
    public void selectCategory(ProjectWorkflowSelectCategorySignal request) {
        throw disabledRuntime("selectCategory", request.projectId());
    }

    @Override
    public void submitIntake(ProjectWorkflowSubmitIntakeSignal request) {
        throw disabledRuntime("submitIntake", request.projectId());
    }

    @Override
    public void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request) {
        throw disabledRuntime("submitPlanningMessage", request.projectId());
    }

    @Override
    public void approveBrief(ProjectWorkflowApproveBriefSignal request) {
        throw disabledRuntime("approveBrief", request.projectId());
    }

    @Override
    public void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request) {
        throw disabledRuntime("requestBriefRevision", request.projectId());
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        throw disabledRuntime("requestGeneration", request.projectId());
    }

    @Override
    public void cancelProject(java.util.UUID projectId) {
        throw disabledRuntime("cancelProject", projectId);
    }

    private BusinessException disabledRuntime(String operation, java.util.UUID projectId) {
        log.error(
                "Temporal 비활성화 상태에서 project workflow 호출이 발생했습니다: operation={} project_id={}. APP_TEMPORAL_ENABLED=true 및 Temporal 런타임 상태를 확인하세요.",
                operation,
                projectId
        );
        return new BusinessException(
                ErrorCode.SERVER_CONFIG_ERROR,
                "Project workflow runtime is disabled. APP_TEMPORAL_ENABLED=true 및 Temporal 서버/worker 상태를 확인하세요."
        );
    }
}
