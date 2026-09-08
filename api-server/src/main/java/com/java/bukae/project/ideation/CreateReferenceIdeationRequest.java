package com.java.bukae.project.ideation;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import jakarta.validation.constraints.Pattern;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.annotation.JsonDeserialize;

import java.util.List;

@JsonIgnoreProperties(ignoreUnknown = false)
@JsonDeserialize(using = CreateReferenceIdeationRequestDeserializer.class)
public record CreateReferenceIdeationRequest(
        @NotEmpty @Size(min = 2, max = 2) List<@Valid SourceSelection> sources
) {
    @JsonIgnoreProperties(ignoreUnknown = false)
    public record SourceSelection(
            @NotNull @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$") String sourceId,
            @NotNull @Pattern(regexp = "(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$") String referenceAnalysisId
    ) { }
}
