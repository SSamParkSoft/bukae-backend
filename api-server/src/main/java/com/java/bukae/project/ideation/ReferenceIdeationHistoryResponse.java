package com.java.bukae.project.ideation;

import java.util.List;

public record ReferenceIdeationHistoryResponse(
        String schemaVersion, List<ReferenceIdeationResponse> items, int limit, int offset, boolean hasMore
) {
    public static final String SCHEMA_VERSION = "reference-ideation-history.v1";
}
