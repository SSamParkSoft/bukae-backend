package com.java.bukae.project.dto.request;

import java.util.List;

public record HistoryBatchMutationRequest(
        List<HistoryMutationSelection> items,
        String visibility
) {
}
