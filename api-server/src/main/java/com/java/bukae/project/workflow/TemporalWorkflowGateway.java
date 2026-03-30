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
import java.util.UUID;

public interface TemporalWorkflowGateway {

    ProjectWorkflowStartResult startProjectWorkflow(ProjectWorkflowStartRequest request);

    void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request);

    void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request);

    void selectCategory(ProjectWorkflowSelectCategorySignal request);

    void submitIntake(ProjectWorkflowSubmitIntakeSignal request);

    void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request);

    void approveBrief(ProjectWorkflowApproveBriefSignal request);

    void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request);

    void requestGeneration(ProjectWorkflowCreateGenerationSignal request);

    void cancelProject(UUID projectId);
}
