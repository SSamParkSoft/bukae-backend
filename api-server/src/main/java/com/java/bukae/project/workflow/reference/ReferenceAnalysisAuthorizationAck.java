package com.java.bukae.project.workflow.reference;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceAnalysisAuthorizationAck(
        String schemaVersion,
        UUID referenceAnalysisId,
        UUID sourceId,
        String status,
        String creditStatus,
        LocalDateTime recordedAt,
        String error
) {
    public ReferenceAnalysisAuthorizationAck {
        if (!ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("invalid authorization ACK version");
        }
    }
}
