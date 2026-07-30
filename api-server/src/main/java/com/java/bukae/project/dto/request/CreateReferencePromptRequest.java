package com.java.bukae.project.dto.request;

import com.java.bukae.project.entity.ReferencePromptPhase;
import com.java.bukae.project.entity.ReferenceSourceType;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CreateReferencePromptRequest(
        @NotNull ReferenceSourceType sourceType,
        @NotNull UUID sourceId,
        @NotNull ReferencePromptPhase phase,
        @Min(1) int questionNumber
) {
}
