package com.java.bukae.project.dto.response;

import java.util.List;
import java.util.UUID;

public record DeleteStorageAssetsResponse(
        UUID projectId,
        String bucket,
        List<String> requestedPaths,
        int deletedCount,
        List<StorageAssetResponse> deletedAssets
) {
}
