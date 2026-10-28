package com.java.bukae.project.repository;

import java.time.LocalDateTime;
import java.util.UUID;

public interface CombinedHistoryRowProjection {

    boolean getHasNext();

    String getItemType();

    UUID getItemId();

    LocalDateTime getOccurredAt();

    UUID getProjectId();

    UUID getReferenceAnalysisId();

    UUID getSourceId();

    String getReferenceTitle();

    String getReferenceMemo();

    String getReferenceSourceMetadata();

    String getReferencePlatform();

    String getReferencePlatformVideoId();

    String getReferenceThumbnailStorageKey();

    String getReferenceStatus();

    String getReferenceFailure();

    LocalDateTime getReferenceCreatedAt();

    LocalDateTime getReferenceUpdatedAt();

    UUID[] getCategoryIds();

    UUID getCommonAnalysisId();

    UUID[] getCommonSourceIds();

    UUID[] getCommonReferenceAnalysisIds();

    String[] getCommonPlatforms();

    String[] getCommonThumbnailStorageKeys();

    String getCommonTitle();

    String getCommonMemo();

    String getCommonStatus();

    String getCommonFailure();

    LocalDateTime getCommonCreatedAt();

    LocalDateTime getCommonUpdatedAt();

    UUID[] getCommonCategoryIds();

    String getCommonContractVersion();

    Integer[] getCommonPresentationOrdinals();

    UUID[] getCommonPresentationSourceIds();

    UUID[] getCommonPresentationReferenceAnalysisIds();

    String[] getCommonPresentationPlatforms();

    String[] getCommonPresentationPlatformVideoIds();

    String[] getCommonPresentationSourceUrls();
}
