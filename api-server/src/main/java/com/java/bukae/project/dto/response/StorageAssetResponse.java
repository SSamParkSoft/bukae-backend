package com.java.bukae.project.dto.response;

public record StorageAssetResponse(
        String bucket,
        String path,
        String name,
        String assetType,
        String publicUrl,
        Long sizeBytes,
        String mimeType,
        String createdAt,
        String updatedAt,
        String lastAccessedAt
) {
}
