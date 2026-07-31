package com.java.bukae.project.workflow.reference;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceAnalysisFailureAck(
        String schemaVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        String status,
        String resultStatus,
        String creditStatus,
        LocalDateTime recordedAt,
        String error
) {
    public ReferenceAnalysisFailureAck {
        if (!ReferenceIntelligenceTemporalContract.FAILURE_ACK_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("invalid failure ACK version");
        }
    }
}
