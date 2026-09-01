package com.java.bukae.project.dto.response;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

import java.util.List;
import java.util.UUID;

/** Opt-in-only extension; the unwrapped V3 response remains byte-compatible when absent. */
public record CommonReferenceAnalysisSelectedReferencesResponse(
        @JsonUnwrapped CommonReferenceAnalysisResponse response,
        @JsonInclude(JsonInclude.Include.ALWAYS) List<CommonSelectedReferenceEmbed> selectedReferences
) {
    public record CommonSelectedReferenceEmbed(
            UUID sourceId,
            UUID referenceAnalysisId,
            String platform,
            String platformVideoId,
            String sourceUrl
    ) {
    }
}
