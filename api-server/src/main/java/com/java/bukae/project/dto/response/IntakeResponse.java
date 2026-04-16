package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.IntakeSubmission;
import com.java.bukae.project.entity.ProductFactSheet;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

public record IntakeResponse(
        UUID projectId,
        UUID intakeSubmissionId,
        Integer versionNo,
        String category,
        String intakeStatus,
        Map<String, Object> rawFormPayload,
        Map<String, Object> normalizedFormPayload,
        UUID productFactSheetId,
        Map<String, Object> productFactSheet,
        String projectStatus,
        String currentStep,
        LocalDateTime submittedAt
) {

    public static IntakeResponse from(
            UUID projectId,
            String projectStatus,
            String currentStep,
            IntakeSubmission intakeSubmission,
            ProductFactSheet productFactSheet
    ) {
        return new IntakeResponse(
                projectId,
                intakeSubmission.getIntakeSubmissionId(),
                intakeSubmission.getVersionNo(),
                intakeSubmission.getCategory().canonicalName(),
                intakeSubmission.getStatus().name(),
                intakeSubmission.getRawFormPayload(),
                intakeSubmission.getNormalizedFormPayload(),
                productFactSheet != null ? productFactSheet.getProductFactSheetId() : null,
                productFactSheet != null ? productFactSheet.getFactSheetPayload() : null,
                projectStatus,
                currentStep,
                intakeSubmission.getSubmittedAt()
        );
    }
}
