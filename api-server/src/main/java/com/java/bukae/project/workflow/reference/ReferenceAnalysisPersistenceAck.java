package com.java.bukae.project.workflow.reference;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceAnalysisPersistenceAck(
        String schemaVersion,
        String contractVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        String status,
        String resultStatus,
        String accessStatus,
        UUID persistenceAckId,
        LocalDateTime recordedAt,
        String error
) {
    public ReferenceAnalysisPersistenceAck {
        if (!ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION.equals(schemaVersion)
                || !com.java.bukae.project.entity.ReferenceAnalysis.CONTRACT_VERSION_V3.equals(contractVersion)) {
            throw new IllegalArgumentException("invalid persistence ACK version");
        }
    }
}
