package com.java.bukae.project.dto.response;

import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;

import java.util.UUID;

public record ReferenceArtifactUnlockResponse(
        UUID referenceAnalysisId,
        ReferenceArtifactUnlockRequest.ArtifactType artifactType,
        boolean unlocked,
        boolean chargedNow,
        long chargedCredits,
        long remainingBalance,
        boolean promptUnlocked,
        boolean reportUnlocked,
        boolean idempotentReplay
) {
}
