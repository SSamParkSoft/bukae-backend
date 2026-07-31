package com.java.bukae.project.workflow.reference;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;

import java.util.Map;

@ActivityInterface
public interface ReferenceAnalysisTemporalActivities {

    @ActivityMethod(name = ReferenceIntelligenceTemporalContract.MARK_METADATA_PENDING)
    void markReferenceAnalysisMetadataPending(Map<String, Object> request);

    @ActivityMethod(name = ReferenceIntelligenceTemporalContract.AUTHORIZE_REFERENCE_ANALYSIS)
    ReferenceAnalysisAuthorizationAck authorizeReferenceAnalysis(Map<String, Object> request);

    @ActivityMethod(name = ReferenceIntelligenceTemporalContract.PERSIST_REFERENCE_ANALYSIS_RESULT)
    ReferenceAnalysisPersistenceAck persistReferenceAnalysisResult(Map<String, Object> request);

    @ActivityMethod(name = ReferenceIntelligenceTemporalContract.RECORD_REFERENCE_ANALYSIS_FAILURE)
    ReferenceAnalysisFailureAck recordReferenceAnalysisFailure(Map<String, Object> request);
}
