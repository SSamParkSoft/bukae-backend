package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface CommonReferenceAnalysisTemporalActivities {
    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.MARK_ANALYZING)
    void markCommonReferenceAnalyzing(Map<String, Object> request);
}
