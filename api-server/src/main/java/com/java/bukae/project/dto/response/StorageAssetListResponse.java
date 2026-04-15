package com.java.bukae.project.dto.response;

import java.util.List;
import java.util.UUID;

public record StorageAssetListResponse(
        UUID projectId,
        boolean configured,
        String bucket,
        String sourcePrefix,
        List<StorageAssetResponse> assets
) {
}
