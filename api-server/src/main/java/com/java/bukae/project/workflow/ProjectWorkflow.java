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
import io.temporal.workflow.SignalMethod;
import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface ProjectWorkflow {

    @WorkflowMethod(name = ProjectWorkflowTypes.PROJECT_WORKFLOW)
    void run(ProjectWorkflowStartRequest request);

    @SignalMethod(name = ProjectWorkflowSignals.SUBMIT_BENCHMARK)
    void submitBenchmark(ProjectWorkflowSubmitBenchmarkSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.SUBMIT_REFERENCE_SELECTION)
    void submitReferenceSelection(ProjectWorkflowSubmitReferenceSelectionSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.SELECT_CATEGORY)
    void selectCategory(ProjectWorkflowSelectCategorySignal request);

    @SignalMethod(name = ProjectWorkflowSignals.SUBMIT_INTAKE)
    void submitIntake(ProjectWorkflowSubmitIntakeSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.SUBMIT_PLANNING_MESSAGE)
    void submitPlanningMessage(ProjectWorkflowSubmitPlanningMessageSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.APPROVE_BRIEF)
    void approveBrief(ProjectWorkflowApproveBriefSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.REQUEST_BRIEF_REVISION)
    void requestBriefRevision(ProjectWorkflowRequestBriefRevisionSignal request);

    @SignalMethod(name = ProjectWorkflowSignals.REQUEST_GENERATION)
    void requestGeneration(ProjectWorkflowCreateGenerationSignal request);
}
