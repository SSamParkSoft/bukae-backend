package com.java.bukae.project.workflow.reference;

/**
 * Versioned Backend side of the reference-intelligence Temporal transport.
 * The Backend records durable state and dispatches these payloads; it never
 * deletes the AI-owned work file.
 */
public final class ReferenceIntelligenceTemporalContract {

    public static final String INDIVIDUAL_WORKFLOW = "ReferenceAnalysisWorkflow";
    public static final String COMMON_WORKFLOW = "CommonReferenceAnalysisWorkflow";
    public static final String PROMPT_WORKFLOW = "ReferencePromptWorkflow";

    public static final String WORKFLOW_TASK_QUEUE = "reference-intelligence-workflow";
    public static final String AI_ANALYSIS_TASK_QUEUE = "reference-intelligence-analysis";
    public static final String BACKEND_PERSISTENCE_TASK_QUEUE = "reference-intelligence-persistence";
    public static final String AI_LIFECYCLE_TASK_QUEUE = "project-lifecycle";

    public static final String BACKEND_WORKER = "ReferenceIntelligencePersistenceWorker";
    public static final String AI_WORKER = "ReferenceIntelligenceAiWorker";

    public static final String FETCH_REFERENCE_METADATA = "fetchReferenceMetadata";
    public static final String METADATA_PAYLOAD_VERSION = "reference-metadata.v1";
    public static final String PERSIST_REFERENCE_ANALYSIS_RESULT = "persistReferenceAnalysisResult";
    public static final String PERSIST_COMMON_REFERENCE_RESULT = "persistCommonReferenceResult";
    public static final String RECORD_CLEANUP_RECEIPT = "record_cleanup_receipt.v1";
    public static final String CLEANUP_RECEIPT_VERSION = "reference_cleanup_receipt.v1";
    public static final String DELETE_AI_OWNED_REFERENCE_WORK_FILE = "delete_ai_owned_reference_work_file.v1";
    public static final String DELETE_WORK_FILE_IMPLEMENTATION = "delete_ai_owned_reference_work_file";
    public static final String DELETE_PAYLOAD_VERSION = "reference-work-file-delete.v1";
    public static final String AI_WORKER_SETTINGS_QUEUE = "settings.temporal_project_task_queue";

    private ReferenceIntelligenceTemporalContract() {
    }
}
