package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.entity.ReferencePrompt;
import com.java.bukae.project.entity.ReferencePromptStatus;
import com.java.bukae.project.entity.ReferenceSourceType;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferencePromptResponse(
        UUID promptId,
        String schemaVersion,
        ReferenceSourceType sourceType,
        UUID sourceId,
        String phase,
        int questionNumber,
        ReferencePromptStatus status,
        String promptText,
        ReferenceFailure failure,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static ReferencePromptResponse from(ReferencePrompt prompt) {
        return new ReferencePromptResponse(
                prompt.getPromptId(),
                "reference-prompt.v1",
                prompt.getSourceType(),
                prompt.getSourceId(),
                prompt.getPhase().name(),
                prompt.getQuestionNumber(),
                prompt.getStatus(),
                prompt.getPromptText(),
                prompt.getFailure(),
                prompt.getCreatedAt(),
                prompt.getUpdatedAt()
        );
    }
}
