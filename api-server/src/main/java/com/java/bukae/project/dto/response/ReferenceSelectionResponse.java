package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceSelection;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public record ReferenceSelectionResponse(
        UUID projectId,
        UUID referenceSelectionId,
        UUID benchmarkAnalysisId,
        List<String> selectedDimensions,
        String selectionNotes,
        String projectStatus,
        String currentStep,
        LocalDateTime createdAt
) {

    public static ReferenceSelectionResponse from(
            UUID projectId,
            String projectStatus,
            String currentStep,
            ReferenceSelection selection
    ) {
        return new ReferenceSelectionResponse(
                projectId,
                selection.getReferenceSelectionId(),
                selection.getBenchmarkAnalysisId(),
                selection.getSelectedDimensions(),
                selection.getSelectionNotes(),
                projectStatus,
                currentStep,
                selection.getCreatedAt()
        );
    }
}
