package com.java.bukae.project.ideation;

import com.java.bukae.project.dto.request.ReferenceArtifactUnlockRequest;

import java.util.UUID;

public record ReferenceIdeationArtifactUnlockResponse(
        UUID referenceIdeationId,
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
