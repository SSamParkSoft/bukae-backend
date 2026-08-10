package com.java.bukae.project.workflow.common;

import java.time.LocalDateTime;
import java.util.UUID;

public record CommonReferenceAnalysisPersistenceAck(
        String schemaVersion,
        UUID commonAnalysisId,
        String resultStatus,
        String creditStatus,
        UUID persistenceAckId,
        LocalDateTime recordedAt,
        String ignoredReason,
        String error
) {
}
