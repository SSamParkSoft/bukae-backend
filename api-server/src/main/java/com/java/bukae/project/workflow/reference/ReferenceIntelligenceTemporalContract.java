package com.java.bukae.project.workflow.reference;

/**
 * Versioned Backend side of the reference-intelligence Temporal transport.
 * The Backend records durable state and dispatches these payloads; it never
 * deletes the AI-owned work file.
 */
public final class ReferenceIntelligenceTemporalContract {

    public static final String INDIVIDUAL_WORKFLOW = "ReferenceAnalysisPipelineWorkflow";
    public static final String WORKFLOW_INPUT_VERSION = "reference-analysis-pipeline.v2";
    public static final String WORKFLOW_RESULT_VERSION = "reference-analysis-pipeline-result.v2";
    public static final String WORKFLOW_ID_PREFIX = "reference-analysis:";
    public static final String WORKFLOW_TASK_QUEUE = "reference-intelligence-lifecycle";
    public static final String AI_ANALYSIS_TASK_QUEUE = "reference-intelligence-analysis";
    public static final String BACKEND_PERSISTENCE_TASK_QUEUE = "reference-intelligence-persistence";
    public static final String AI_LIFECYCLE_TASK_QUEUE = WORKFLOW_TASK_QUEUE;

    public static final String BACKEND_WORKER = "ReferenceIntelligencePersistenceWorker";
    public static final String AI_WORKER = "ReferenceIntelligenceAiWorker";

    public static final String FETCH_REFERENCE_METADATA = "fetchReferenceMetadata";
    public static final String CLEANUP_REFERENCE_PREPARED_SOURCE = "cleanupReferencePreparedSource";
    public static final String PREPARED_SOURCE_VERSION = "reference-prepared-source.v1";
    public static final String METADATA_PAYLOAD_VERSION = "reference-metadata.v1";
    public static final String MARK_METADATA_PENDING = "markReferenceAnalysisMetadataPending";
    public static final String AUTHORIZE_REFERENCE_ANALYSIS = "authorizeReferenceAnalysis";
    public static final String AUTHORIZATION_PAYLOAD_VERSION = "reference-analysis-authorization.v2";
    public static final String AUTHORIZATION_ACK_VERSION = "reference-analysis-authorization-ack.v2";
    public static final String ANALYZE_INDIVIDUAL_REFERENCE = "analyzeIndividualReference";
    public static final String INDIVIDUAL_ANALYSIS_PAYLOAD_VERSION = "reference-individual-analysis.v2";
    public static final String PERSIST_REFERENCE_ANALYSIS_RESULT = "persistReferenceAnalysisResult";
    public static final String PERSIST_ANALYSIS_PAYLOAD_VERSION = "reference-analysis-persist.v3";
    public static final String PERSIST_ANALYSIS_ACK_VERSION = "reference-analysis-persist-ack.v3";
    public static final String RECORD_REFERENCE_ANALYSIS_FAILURE = "recordReferenceAnalysisFailure";
    public static final String FAILURE_PAYLOAD_VERSION = "reference-analysis-failure.v2";
    public static final String FAILURE_ACK_VERSION = "reference-analysis-failure-ack.v2";
    public static final String ACTIVITY_RESULT_VERSION = "reference-analysis-activity-result.v3";
    public static final String ACTIVITY_ERROR_VERSION = "reference-analysis-error.v1";
    public static final String ACTIVITY_FAILURE_TYPE = "REFERENCE_ANALYSIS_FAILURE";
    public static final String RECORD_CLEANUP_RECEIPT = "record_cleanup_receipt.v1";
    public static final String CLEANUP_RECEIPT_VERSION = "reference_cleanup_receipt.v1";
    public static final String DELETE_AI_OWNED_REFERENCE_WORK_FILE = "delete_ai_owned_reference_work_file.v1";
    public static final String DELETE_WORK_FILE_IMPLEMENTATION = "delete_ai_owned_reference_work_file";
    public static final String DELETE_PAYLOAD_VERSION = "reference-work-file-delete.v1";
    public static final String AI_WORKER_SETTINGS_QUEUE = "settings.temporal_project_task_queue";

    private ReferenceIntelligenceTemporalContract() {
    }
}
