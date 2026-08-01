package com.java.bukae.project.dto.response;

import java.util.UUID;

public record HistoryMutationFailureResponse(
        String itemType,
        UUID itemId,
        String error
) {
}
