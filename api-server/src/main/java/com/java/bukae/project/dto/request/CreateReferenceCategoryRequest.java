package com.java.bukae.project.dto.request;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateReferenceCategoryRequest(
        @NotBlank @Size(max = 40) String name
) {
}
