package com.java.bukae.project.workflow.common;

public final class CommonReferenceAnalysisTemporalContract {
    public static final String WORKFLOW = "CommonReferenceAnalysisWorkflow";
    public static final String WORKFLOW_INPUT_VERSION = "common-reference-analysis-workflow.v3";
    public static final String INPUT_VERSION = "reference-common-analysis.v4";
    public static final String INPUT_CONTRACT_VERSION = "reference-analysis-common-insights-fixtures.v2";
    public static final String RAW_RESULT_VERSION = "reference-common.v3";
    public static final String PERSISTENCE_VERSION = "common-reference-analysis-persist.v3";
    public static final String AI_ACTIVITY_RESULT_VERSION = "common-reference-analysis-activity-result.v3";
    public static final String PERSISTENCE_ACK_VERSION = "common-reference-analysis-activity-result.v3";
    public static final String FAILURE_ACK_VERSION = "common-reference-analysis-failure-ack.v1";
    public static final String WORKFLOW_ID_PREFIX = "common-reference-analysis:";
    public static final String ANALYZE_COMMON_REFERENCE = "analyzeCommonReference";
    public static final String MARK_ANALYZING = "markCommonReferenceAnalyzing";
    public static final String PERSIST_RESULT = "persistCommonReferenceResult";
    public static final String RECORD_FAILURE = "recordCommonReferenceFailure";
    public static final String LIFECYCLE_TASK_QUEUE = "reference-intelligence-lifecycle";
    public static final String PERSISTENCE_TASK_QUEUE = "reference-intelligence-persistence";
    public static final String AI_TASK_QUEUE = "reference-intelligence-analysis";

    private CommonReferenceAnalysisTemporalContract() {
    }
}
