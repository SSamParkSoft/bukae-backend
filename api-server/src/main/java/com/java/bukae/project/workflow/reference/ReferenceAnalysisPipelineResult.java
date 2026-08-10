package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;

import java.util.UUID;

public record ReferenceAnalysisPipelineResult(
        String schemaVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        ReferenceAnalysisStatus status,
        UUID persistenceAckId,
        ReferenceFailure failure
) {
    public ReferenceAnalysisPipelineResult {
        if (!ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("schemaVersion must be "
                    + ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION);
        }
    }
}
