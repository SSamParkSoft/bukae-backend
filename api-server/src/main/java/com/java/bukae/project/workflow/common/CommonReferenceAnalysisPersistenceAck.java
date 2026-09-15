package com.java.bukae.project.workflow.common;

import java.time.LocalDateTime;
import java.util.UUID;

public record CommonReferenceAnalysisPersistenceAck(
        String schemaVersion,
        String contractVersion,
        UUID commonAnalysisId,
        String resultStatus,
        String accessStatus,
        UUID persistenceAckId,
        LocalDateTime recordedAt,
        String ignoredReason,
        String error
) {
}
