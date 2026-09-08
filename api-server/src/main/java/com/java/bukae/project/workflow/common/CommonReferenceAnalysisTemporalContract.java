package com.java.bukae.project.workflow.common;

public final class CommonReferenceAnalysisTemporalContract {
    public static final String WORKFLOW = "CommonReferenceAnalysisWorkflow";
    public static final String WORKFLOW_INPUT_VERSION = "common-reference-analysis-workflow.v3";
    public static final String PERSISTENCE_VERSION = "common-reference-analysis-persist.v3";
    public static final String PERSISTENCE_ACK_VERSION = "common-reference-analysis-activity-result.v3";
    public static final String FAILURE_ACK_VERSION = "common-reference-analysis-failure-ack.v1";
    public static final String WORKFLOW_ID_PREFIX = "common-reference-analysis:";
    public static final String MARK_ANALYZING = "markCommonReferenceAnalyzing";
    public static final String LIFECYCLE_TASK_QUEUE = "reference-intelligence-lifecycle";
    public static final String PERSISTENCE_TASK_QUEUE = "reference-intelligence-persistence";
    public static final String AI_TASK_QUEUE = "reference-intelligence-analysis";
    public static final String IDEATION_ACTIVITY_RESULT_VERSION = "reference-ideation-activity-result.v1";
    public static final String IDEATION_INPUT_VERSION = "reference-ideation-input.v1";
    public static final String IDEATION_RESULT_VERSION = "reference-ideation.v1";
    public static final String ANALYZE_REFERENCE_IDEATION = "analyzeReferenceIdeation";
    public static final String PERSIST_REFERENCE_IDEATION_RESULT = "persistReferenceIdeationResult";
    public static final String RECORD_REFERENCE_IDEATION_FAILURE = "recordReferenceIdeationFailure";

    private CommonReferenceAnalysisTemporalContract() {
    }
}
