package com.java.bukae.project.dto.internal.response;

import java.util.UUID;

public record PlanningResultPersistenceResponse(
        boolean applied,
        boolean ignored,
        String ignoreReason,
        String projectStatus,
        String currentStep,
        String planningStatus,
        UUID planningSessionId,
        UUID attemptId
) {
    public static PlanningResultPersistenceResponse applied(
            String projectStatus,
            String currentStep,
            String planningStatus,
            UUID planningSessionId,
            UUID attemptId
    ) {
        return new PlanningResultPersistenceResponse(
                true,
                false,
                null,
                projectStatus,
                currentStep,
                planningStatus,
                planningSessionId,
                attemptId
        );
    }

    public static PlanningResultPersistenceResponse ignored(
            String ignoreReason,
            String projectStatus,
            String currentStep,
            String planningStatus,
            UUID planningSessionId,
            UUID attemptId
    ) {
        return new PlanningResultPersistenceResponse(
                false,
                true,
                ignoreReason,
                projectStatus,
                currentStep,
                planningStatus,
                planningSessionId,
                attemptId
        );
    }
}
