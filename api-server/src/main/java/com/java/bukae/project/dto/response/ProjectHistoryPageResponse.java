package com.java.bukae.project.dto.response;

import java.util.List;

public record ProjectHistoryPageResponse(
        List<ProjectHistoryItemResponse> items,
        int page,
        int size,
        long totalElements,
        int totalPages,
        boolean hasPrevious,
        boolean hasNext
) {
}
