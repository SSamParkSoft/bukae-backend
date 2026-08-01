package com.java.bukae.project.workflow.common;

import java.time.LocalDateTime;
import java.util.UUID;

public record CommonReferenceAnalysisFailureAck(
        String schemaVersion,
        UUID commonAnalysisId,
        String resultStatus,
        String creditStatus,
        LocalDateTime recordedAt,
        String ignoredReason,
        String error
) {
}
