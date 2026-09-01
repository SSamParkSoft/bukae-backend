package com.java.bukae.project.repository;

import java.util.UUID;

public interface CommonReferenceThumbnailRowProjection {
    UUID getCommonAnalysisId();
    Integer getOrdinal();
    UUID getLeafSourceId();
    String getPlatform();
    String getOriginType();
    UUID getOriginProjectId();
    UUID getReferenceAnalysisId();
    String getSourceUrl();
    String getPlatformVideoId();
    String getReferenceThumbnailStorageKey();
    String getProjectThumbnailStorageKey();
}
