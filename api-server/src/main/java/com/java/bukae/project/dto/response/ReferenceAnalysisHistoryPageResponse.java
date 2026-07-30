package com.java.bukae.project.dto.response;

import java.util.List;

public record ReferenceAnalysisHistoryPageResponse(
        List<ReferenceAnalysisHistoryItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasNext,
        boolean hasPrevious
) {
}
