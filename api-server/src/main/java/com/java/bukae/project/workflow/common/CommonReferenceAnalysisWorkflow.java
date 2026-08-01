package com.java.bukae.project.workflow.common;

import io.temporal.workflow.WorkflowInterface;
import io.temporal.workflow.WorkflowMethod;

import java.util.Map;

@WorkflowInterface
public interface CommonReferenceAnalysisWorkflow {
    @WorkflowMethod(name = CommonReferenceAnalysisTemporalContract.WORKFLOW)
    Map<String, Object> run(Map<String, Object> request);
}
