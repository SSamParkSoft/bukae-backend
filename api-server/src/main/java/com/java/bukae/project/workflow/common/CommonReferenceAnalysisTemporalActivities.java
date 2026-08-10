package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface CommonReferenceAnalysisTemporalActivities {
    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.MARK_ANALYZING)
    void markCommonReferenceAnalyzing(Map<String, Object> request);

    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.PERSIST_RESULT)
    CommonReferenceAnalysisPersistenceAck persistCommonReferenceResult(Map<String, Object> request);

    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.RECORD_FAILURE)
    CommonReferenceAnalysisFailureAck recordCommonReferenceFailure(Map<String, Object> request);
}
