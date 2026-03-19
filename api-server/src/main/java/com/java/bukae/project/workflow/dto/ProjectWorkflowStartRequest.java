package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowStartRequest(
        UUID projectId,
        UUID userId,
        String title,
        String memo,
        String testLabel
) {
}
