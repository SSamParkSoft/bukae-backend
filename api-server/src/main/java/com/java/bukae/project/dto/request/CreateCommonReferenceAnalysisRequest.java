package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateCommonReferenceAnalysisRequest(
        @NotEmpty @Size(min = 2, max = 5) List<UUID> sourceIds,
        @Size(max = 200) String title
) {
}
