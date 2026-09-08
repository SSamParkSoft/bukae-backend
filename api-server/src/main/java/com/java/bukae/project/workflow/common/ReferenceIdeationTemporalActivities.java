package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface ReferenceIdeationTemporalActivities {
    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.PERSIST_REFERENCE_IDEATION_RESULT)
    CommonReferenceAnalysisPersistenceAck persistReferenceIdeationResult(Map<String, Object> request);

    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.RECORD_REFERENCE_IDEATION_FAILURE)
    CommonReferenceAnalysisFailureAck recordReferenceIdeationFailure(Map<String, Object> request);
}
