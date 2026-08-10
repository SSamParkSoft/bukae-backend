package com.java.bukae.project.dto.request;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.List;

public record CreateCommonHistoryRequest(
        @NotEmpty @Size(max = 5) List<@Valid CommonHistorySelection> items,
        @Size(max = 200) String title
) {
}
