package com.java.bukae.project.repository;

import java.util.UUID;

public interface CommonReferenceThumbnailRowProjection {
    Integer getOrdinal();
    UUID getLeafSourceId();
    String getPlatform();
    String getOriginType();
    UUID getOriginProjectId();
    UUID getReferenceAnalysisId();
    String getReferenceThumbnailStorageKey();
    String getProjectThumbnailStorageKey();
}
