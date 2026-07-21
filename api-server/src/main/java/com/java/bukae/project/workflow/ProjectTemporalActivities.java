package com.java.bukae.project.workflow;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface ProjectTemporalActivities {

    @ActivityMethod(name = "fetchBenchmarkContext")
    Map<String, Object> fetchBenchmarkContext(Map<String, Object> request);

    @ActivityMethod(name = "persistBenchmarkAnalysis")
    void persistBenchmarkAnalysis(Map<String, Object> request);

    @ActivityMethod(name = "updateBenchmarkProgress")
    void updateBenchmarkProgress(Map<String, Object> request);

    @ActivityMethod(name = "fetchPlanningContext")
    Map<String, Object> fetchPlanningContext(Map<String, Object> request);

    @ActivityMethod(name = "persistPlanningResult")
    Map<String, Object> persistPlanningResult(Map<String, Object> request);

    @ActivityMethod(name = "fetchGenerationContext")
    Map<String, Object> fetchGenerationContext(Map<String, Object> request);

    @ActivityMethod(name = "persistGenerationResult")
    void persistGenerationResult(Map<String, Object> request);

    @ActivityMethod(name = "fetchReferenceTemplatePreparationContext")
    Map<String, Object> fetchReferenceTemplatePreparationContext(Map<String, Object> request);

    @ActivityMethod(name = "persistReferenceTemplatePreparationResult")
    void persistReferenceTemplatePreparationResult(Map<String, Object> request);

    @ActivityMethod(name = "recordProjectFailure")
    Map<String, Object> recordProjectFailure(Map<String, Object> request);
}
