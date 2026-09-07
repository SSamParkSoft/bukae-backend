package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface ReferenceIdeationAiActivities {
    @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.ANALYZE_REFERENCE_IDEATION)
    Map<String, Object> analyzeReferenceIdeation(Map<String, Object> request);
}
