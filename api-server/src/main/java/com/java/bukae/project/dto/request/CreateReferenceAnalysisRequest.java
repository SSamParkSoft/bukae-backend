package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;
import java.util.UUID;

public record CreateReferenceAnalysisRequest(
        @NotBlank @Size(max = 2000) String sourceUrl,
        @NotBlank @Size(max = 200) String title,
        @NotEmpty @Size(min = 1, max = 10) List<UUID> categoryIds,
        @Size(max = 1000) String memo
) {
}
