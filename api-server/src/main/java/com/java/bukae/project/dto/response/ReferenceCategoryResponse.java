package com.java.bukae.project.dto.response;

import com.java.bukae.project.entity.ReferenceCategory;

import java.time.LocalDateTime;
import java.util.UUID;

public record ReferenceCategoryResponse(UUID categoryId, String name, LocalDateTime createdAt) {
    public static ReferenceCategoryResponse from(ReferenceCategory category) {
        return new ReferenceCategoryResponse(category.getCategoryId(), category.getName(), category.getCreatedAt());
    }
}
