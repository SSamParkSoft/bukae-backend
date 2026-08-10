package com.java.bukae.project.service;

import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisDispatch;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceAnalysisReplayGuardTest {

    private final ReferenceAnalysisReplayGuard guard = new ReferenceAnalysisReplayGuard();

    @Test
    void replayRequiresAuthoritativeWorkflowLookup() {
        ReferenceAnalysis analysis = analysis();
        ReferenceAnalysisDispatch dispatch = deadLetteredDispatch(analysis.getReferenceAnalysisId());

        ReferenceAnalysisReplayGuard.Eligibility result = guard.evaluate(
                dispatch, analysis, Optional.empty());

        assertThat(result.allowed()).isFalse();
        assertThat(result.reason()).isEqualTo("REPLAY_REQUIRES_AUTHORITATIVE_WORKFLOW_LOOKUP");
    }

    @Test
    void replayAcceptsOnlyPersistedPreAcceptEvidenceWithoutCreditOrAck() {
        ReferenceAnalysis analysis = analysis();
        analysis.fail(ReferenceFailure.INTERNAL);
        ReferenceAnalysisDispatch dispatch = deadLetteredDispatch(analysis.getReferenceAnalysisId());

        ReferenceAnalysisReplayGuard.Eligibility result = guard.evaluate(
                dispatch, analysis, Optional.of(false));

        assertThat(result.allowed()).isTrue();
    }

    @Test
    void replayRejectsUnknownStartClassification() {
        ReferenceAnalysis analysis = analysis();
        analysis.fail(ReferenceFailure.INTERNAL);
        ReferenceAnalysisDispatch dispatch = deadLetteredDispatch(analysis.getReferenceAnalysisId());
        dispatch.markFailed("code=UNKNOWN_START_RESULT", LocalDateTime.now());

        ReferenceAnalysisReplayGuard.Eligibility result = guard.evaluate(
                dispatch, analysis, Optional.of(false));

        assertThat(result.allowed()).isFalse();
        assertThat(result.reason()).isEqualTo("PRE_ACCEPT_EVIDENCE_MISSING");
    }

    private ReferenceAnalysis analysis() {
        return ReferenceAnalysis.builder()
                .referenceAnalysisId(UUID.randomUUID())
                .userId(UUID.randomUUID())
                .sourceId(UUID.randomUUID())
                .sourceUrl("https://youtu.be/video")
                .platform("YOUTUBE")
                .platformVideoId("video")
                .title("title")
                .idempotencyKey("key")
                .categories(Set.of())
                .status(ReferenceAnalysisStatus.FAILED)
                .build();
    }

    private ReferenceAnalysisDispatch deadLetteredDispatch(UUID analysisId) {
        ReferenceAnalysisDispatch dispatch = ReferenceAnalysisDispatch.pending(
                analysisId, UUID.randomUUID(), "key", "hash", "reference-analysis:" + analysisId,
                Map.of("referenceAnalysisId", analysisId));
        for (int i = 0; i < 10; i++) {
            dispatch.markDispatching(LocalDateTime.now());
            dispatch.markFailed(
                    "code=TEMPORAL_FRONTEND_UNAVAILABLE_PRE_ACCEPT", LocalDateTime.now());
        }
        return dispatch;
    }
}
