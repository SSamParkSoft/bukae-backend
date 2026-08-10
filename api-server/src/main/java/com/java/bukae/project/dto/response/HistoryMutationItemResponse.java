package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.HistoryVisibility;

import java.util.UUID;

public record HistoryMutationItemResponse(
        String itemType,
        UUID itemId,
        HistoryVisibility visibility,
        String status,
        String title
) {
}
