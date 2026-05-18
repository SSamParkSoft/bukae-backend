package com.java.bukae.project.workflow;

import com.java.bukae.project.entity.ProjectWorkflowOutboxSignalType;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public record ProjectWorkflowCommandEnvelope(
        ProjectWorkflowOutboxSignalType signalType,
        UUID projectId,
        String commandType,
        String commandIdempotencyKey,
        Map<String, Object> signalPayload,
        Map<String, Object> dedupePayload
) {
    public ProjectWorkflowCommandEnvelope {
        if (signalType == null) {
            throw new IllegalArgumentException("signalType must not be null");
        }
        if (projectId == null) {
            throw new IllegalArgumentException("projectId must not be null");
        }
        commandType = normalizeCommandType(commandType, signalType);
        commandIdempotencyKey = normalizeOptional(commandIdempotencyKey);
        signalPayload = copy(signalPayload);
        dedupePayload = dedupePayload == null || dedupePayload.isEmpty()
                ? signalPayload
                : copy(dedupePayload);
    }

    private static String normalizeCommandType(String commandType, ProjectWorkflowOutboxSignalType signalType) {
        String normalized = normalizeOptional(commandType);
        return normalized != null ? normalized : signalType.name().toLowerCase();
    }

    private static String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return value.trim();
    }

    private static Map<String, Object> copy(Map<String, Object> payload) {
        if (payload == null || payload.isEmpty()) {
            return Map.of();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(payload));
    }
}
