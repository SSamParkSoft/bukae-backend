package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowSelectCategorySignal(
        UUID projectId,
        String category
) {
}
