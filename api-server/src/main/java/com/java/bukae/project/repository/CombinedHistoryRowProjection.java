package com.java.bukae.project.repository;

import java.time.LocalDateTime;
import java.util.UUID;

public interface CombinedHistoryRowProjection {

    String getItemType();

    UUID getItemId();

    LocalDateTime getOccurredAt();

    UUID getProjectId();

    UUID getReferenceAnalysisId();

    UUID getSourceId();

    String getReferenceTitle();

    String getReferencePlatform();

    String getReferencePlatformVideoId();

    String getReferenceStatus();

    String getReferenceFailure();

    LocalDateTime getReferenceCreatedAt();

    LocalDateTime getReferenceUpdatedAt();

    UUID[] getCategoryIds();
}
