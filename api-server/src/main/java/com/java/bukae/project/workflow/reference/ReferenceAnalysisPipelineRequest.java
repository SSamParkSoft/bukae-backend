package com.java.bukae.project.workflow.reference;

import java.util.Map;
import java.util.UUID;

public record ReferenceAnalysisPipelineRequest(
        String schemaVersion,
        String contractVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        UUID userId,
        Map<String, Object> source,
        String requestHash,
        String workflowId
) {
    public ReferenceAnalysisPipelineRequest {
        if (!ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("schemaVersion must be "
                    + ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION);
        }
        if (!com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3.equals(contractVersion)
                || referenceAnalysisId == null || sourceId == null || userId == null || source == null
                || requestHash == null || workflowId == null) {
            throw new IllegalArgumentException("reference workflow input is incomplete");
        }
    }
}
