package com.java.bukae.monitoring.dto.response;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public record AdminFailureInvestigationResponse(
        UserSummary user,
        List<ProjectSummary> projects
) {

    public record UserSummary(
            UUID userId,
            String email,
            String name,
            String status
    ) {
    }

    public record ProjectSummary(
            UUID projectId,
            String status,
            String currentStep,
            String category,
            String title,
            String benchmarkUrl,
            String workflowId,
            String runId,
            String lastErrorCode,
            String lastErrorMessage,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            Map<String, String> grafanaLinks
    ) {
    }
}
