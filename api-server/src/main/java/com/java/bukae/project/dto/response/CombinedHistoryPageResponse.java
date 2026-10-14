package com.java.bukae.project.dto.response;

import java.util.List;

public record CombinedHistoryPageResponse(
        List<CombinedHistoryItemResponse> items,
        int page,
        int size,
        boolean hasPrevious,
        boolean hasNext
) {
}
