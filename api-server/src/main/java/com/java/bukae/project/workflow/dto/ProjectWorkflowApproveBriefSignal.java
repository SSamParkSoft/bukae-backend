package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowApproveBriefSignal(
        UUID projectId,
        UUID briefVersionId,
        UUID approvedByUserId
) {
}
