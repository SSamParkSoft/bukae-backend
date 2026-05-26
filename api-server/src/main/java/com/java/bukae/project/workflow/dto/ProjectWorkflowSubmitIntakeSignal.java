package com.java.bukae.project.workflow.dto;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.Collections;

public record ProjectWorkflowSubmitIntakeSignal(
        UUID projectId,
        UUID intakeSubmissionId,
        String category,
        Map<String, Object> normalizedPayload
) {
    public ProjectWorkflowSubmitIntakeSignal {
        normalizedPayload = normalizedPayload == null
                ? Map.of()
                : Collections.unmodifiableMap(new LinkedHashMap<>(normalizedPayload));
    }
}
