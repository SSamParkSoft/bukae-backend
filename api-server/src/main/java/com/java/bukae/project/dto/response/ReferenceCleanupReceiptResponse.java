package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceCleanupStatus;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceCleanupReceiptResponse(
        String receiptVersion,
        UUID sourceId,
        String workFileId,
        ReferenceCleanupStatus cleanupStatus,
        String idempotencyKey,
        LocalDateTime deadlineAt,
        LocalDateTime recordedAt,
        int attempt,
        LocalDateTime deletedAt,
        String error
) {
}
