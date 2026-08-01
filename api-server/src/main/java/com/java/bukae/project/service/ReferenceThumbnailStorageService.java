package com.java.bukae.project.service;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.repository.ReferenceAnalysisRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class ReferenceThumbnailStorageService {

    private final ReferenceAnalysisRepository referenceAnalysisRepository;
    private final ProjectStorageAssetService projectStorageAssetService;

    public String signForOwner(UUID userId, UUID referenceAnalysisId, String thumbnailStorageKey) {
        if (userId == null || referenceAnalysisId == null || !StringUtils.hasText(thumbnailStorageKey)) {
            return null;
        }
        ReferenceAnalysis analysis = referenceAnalysisRepository
                .findByReferenceAnalysisIdAndUserId(referenceAnalysisId, userId)
                .orElse(null);
        if (analysis == null || !isExactKey(userId, referenceAnalysisId, thumbnailStorageKey)) {
            return null;
        }
        String signed = projectStorageAssetService.createSignedAssetUrl(thumbnailStorageKey);
        return StringUtils.hasText(signed) ? signed : null;
    }

    public boolean isExactKey(UUID userId, UUID referenceAnalysisId, String thumbnailStorageKey) {
        return thumbnailStorageKey != null
                && thumbnailStorageKey.equals(expectedKey(userId, referenceAnalysisId));
    }

    public String expectedKey(UUID userId, UUID referenceAnalysisId) {
        return "users/" + userId
                + "/projects/reference-" + referenceAnalysisId
                + "/benchmark/submissions/reference-" + referenceAnalysisId
                + "/thumbnail.jpg";
    }
}
