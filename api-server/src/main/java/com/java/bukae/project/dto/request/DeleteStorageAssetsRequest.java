package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;

import java.util.List;

public record DeleteStorageAssetsRequest(
        @NotEmpty List<@NotBlank String> paths
) {
}
