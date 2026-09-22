package com.java.bukae.project.dto.request;

import java.util.List;
import java.util.UUID;

public record HistoryMutationRequest(
        String title,
        String visibility,
        String memo,
        List<UUID> categoryIds
) {
    public HistoryMutationRequest(String title, String visibility) {
        this(title, visibility, null, null);
    }
}
