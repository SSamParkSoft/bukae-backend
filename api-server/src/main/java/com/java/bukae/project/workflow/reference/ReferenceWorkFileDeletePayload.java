package com.java.bukae.project.workflow.reference;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceWorkFileDeletePayload(
        String schemaVersion,
        UUID sourceId,
        String workFileId,
        String workFilePath,
        String trigger,
        UUID persistenceAckId,
        LocalDateTime expiresAt,
        String idempotencyKey
) {
    public ReferenceWorkFileDeletePayload {
        if (!ReferenceIntelligenceTemporalContract.DELETE_PAYLOAD_VERSION.equals(schemaVersion)) {
            throw new IllegalArgumentException("schemaVersion must be reference-work-file-delete.v1");
        }
        if (!switch (trigger) {
            case "persistence_ack", "failure_expiry", "durable_expiry" -> true;
            default -> false;
        }) {
            throw new IllegalArgumentException("unsupported reference cleanup trigger");
        }
    }
}
