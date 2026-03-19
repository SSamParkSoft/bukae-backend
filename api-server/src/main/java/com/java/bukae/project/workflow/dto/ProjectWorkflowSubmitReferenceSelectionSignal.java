package com.java.bukae.project.workflow.dto;

import java.util.List;
import java.util.UUID;

public record ProjectWorkflowSubmitReferenceSelectionSignal(
        UUID projectId,
        UUID referenceSelectionId,
        UUID benchmarkAnalysisId,
        List<String> selectedDimensions,
        String selectionNotes
) {
    public ProjectWorkflowSubmitReferenceSelectionSignal {
        selectedDimensions = selectedDimensions == null
                ? List.of()
                : List.copyOf(selectedDimensions);
    }
}
