package com.java.bukae.project.dto.response;

import java.util.List;

public record HistoryMutationBatchResponse(
        List<HistoryMutationItemResponse> items,
        List<HistoryMutationFailureResponse> failed
) {
}
