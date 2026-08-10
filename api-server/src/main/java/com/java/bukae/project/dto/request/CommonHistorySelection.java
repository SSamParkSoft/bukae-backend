package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record CommonHistorySelection(
        @NotNull String itemType,
        @NotNull UUID itemId
) {
}
