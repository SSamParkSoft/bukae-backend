package com.java.bukae.project.dto.response;

import java.util.List;

public record CombinedHistoryPageResponse(
        List<CombinedHistoryItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasPrevious,
        boolean hasNext
) {
}
