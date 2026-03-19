package com.java.bukae.project.workflow.dto;

import java.util.UUID;

public record ProjectWorkflowRequestBriefRevisionSignal(
        UUID projectId,
        UUID briefVersionId,
        String revisionNote
) {
}
