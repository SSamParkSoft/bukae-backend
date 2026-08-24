package com.java.bukae.project.workflow.reference;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/** Allowlisted, independently verified Temporal persistence evidence. */
public record ReferenceRecoveryEvidence(
        UUID referenceAnalysisId,
        UUID sourceId,
        UUID userId,
        UUID creditEventId,
        String payloadSha256,
        Map<String, Object> resultPayload,
        BigDecimal durationSec,
        List<Map<String, Object>> timecodes,
        UUID persistenceAckId,
        String thumbnailStorageKey
) {
}
