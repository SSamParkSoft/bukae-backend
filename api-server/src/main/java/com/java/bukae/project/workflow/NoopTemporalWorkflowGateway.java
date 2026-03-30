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
import lombok.extern.slf4j.Slf4j;

@Slf4j
public class NoopTemporalWorkflowGateway implements TemporalWorkflowGateway {

    @Override
    public ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request) {
        log.info("Temporal 비활성화 상태로 프로젝트 workflow start를 건너뜁니다: project_id={}", request.projectId());
        return ProjectWorkflowStartResult.skipped();
    }

    @Override
    public void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request) {
        log.debug("Temporal 비활성화로 submitBenchmark signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request) {
        log.debug("Temporal 비활성화로 submitReferenceSelection signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void selectCategory(ProjectWorkflowSelectCategorySignal request) {
        log.debug("Temporal 비활성화로 selectCategory signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void submitIntake(ProjectWorkflowSubmitIntakeSignal request) {
        log.debug("Temporal 비활성화로 submitIntake signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request) {
        log.debug("Temporal 비활성화로 submitPlanningMessage signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void approveBrief(ProjectWorkflowApproveBriefSignal request) {
        log.debug("Temporal 비활성화로 approveBrief signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request) {
        log.debug("Temporal 비활성화로 requestBriefRevision signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void requestGeneration(ProjectWorkflowCreateGenerationSignal request) {
        log.debug("Temporal 비활성화로 requestGeneration signal을 건너뜁니다: project_id={}", request.projectId());
    }

    @Override
    public void cancelProject(java.util.UUID projectId) {
        log.debug("Temporal 비활성화로 cancelProject 요청을 건너뜁니다: project_id={}", projectId);
    }
}
