package com.java.bukae.project.workflow.reference;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

@WorkflowInterface
public interface ReferenceAnalysisPipelineWorkflow {

    @WorkflowMethod(name = ReferenceIntelligenceTemporalContract.INDIVIDUAL_WORKFLOW)
    ReferenceAnalysisPipelineResult run(ReferenceAnalysisPipelineRequest request);
}
