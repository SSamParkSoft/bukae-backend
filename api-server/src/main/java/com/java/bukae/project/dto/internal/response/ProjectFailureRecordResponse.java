package com.java.bukae.project.dto.internal.response;

import java.util.UUID;

public record ProjectFailureRecordResponse(
        String status,
        UUID projectId,
        UUID benchmarkSubmissionId,
        String projectStatus,
        String submissionStatus,
        String creditStatus,
        long releasedAmount
) {
}
