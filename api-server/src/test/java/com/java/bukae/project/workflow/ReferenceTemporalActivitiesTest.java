package com.java.bukae.project.workflow;

import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisAuthorizationAck;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisFailureAck;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisPersistenceAck;
import com.java.bukae.project.workflow.reference.ReferenceAnalysisTemporalActivitiesImpl;
import com.java.bukae.project.workflow.reference.ReferenceIntelligenceTemporalContract;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceTemporalActivitiesTest {

    @Mock
    private ReferenceIntelligenceService referenceIntelligenceService;

    @Test
    void authorizeActivity_delegatesMetadataAndReturnsReservedAck() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(referenceIntelligenceService.authorizeAfterMetadata(
                eq(userId), eq(referenceAnalysisId), eq(120.0d), eq(List.of())))
                .thenReturn(response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.ANALYZING));

        ReferenceAnalysisAuthorizationAck ack = activities.authorizeReferenceAnalysis(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "metadata", Map.of("durationSec", 120.0d),
                "timecodes", List.of()));

        verify(referenceIntelligenceService).authorizeAfterMetadata(
                userId, referenceAnalysisId, 120.0d, List.of());
        assertThat(ack.schemaVersion()).isEqualTo(ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION);
        assertThat(ack.status()).isEqualTo("AUTHORIZED");
        assertThat(ack.creditStatus()).isEqualTo("RESERVED");
    }

    @Test
    void persistenceActivity_returnsCommitAckBeforeWorkflowCanExposeCompleted() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID persistenceAckId = UUID.randomUUID();
        when(referenceIntelligenceService.persistIndividualResult(
                eq(userId), eq(referenceAnalysisId), eq(Map.of("schemaVersion", "reference-individual.v1")),
                eq(List.of()), eq(persistenceAckId)))
                .thenReturn(response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.COMPLETED));

        ReferenceAnalysisPersistenceAck ack = activities.persistReferenceAnalysisResult(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "persistenceAckId", persistenceAckId,
                "result", Map.of("schemaVersion", "reference-individual.v1"),
                "timecodes", List.of()));

        assertThat(ack.status()).isEqualTo("APPLIED");
        assertThat(ack.resultStatus()).isEqualTo("COMPLETED");
        assertThat(ack.creditStatus()).isEqualTo("COMMITTED");
        assertThat(ack.persistenceAckId()).isEqualTo(persistenceAckId);
    }

    @Test
    void failureActivity_mapsUnknownFailureToInternalAndReturnsTerminalReleaseAck() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(referenceIntelligenceService.recordFailure(
                userId, referenceAnalysisId, ReferenceFailure.INTERNAL))
                .thenReturn(response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.FAILED));

        ReferenceAnalysisFailureAck ack = activities.recordReferenceAnalysisFailure(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "failure", "UNKNOWN_FAILURE",
                "retryable", false));

        verify(referenceIntelligenceService).recordFailure(
                userId, referenceAnalysisId, ReferenceFailure.INTERNAL);
        assertThat(ack.schemaVersion()).isEqualTo(ReferenceIntelligenceTemporalContract.FAILURE_ACK_VERSION);
        assertThat(ack.status()).isEqualTo("APPLIED");
        assertThat(ack.resultStatus()).isEqualTo("FAILED");
        assertThat(ack.creditStatus()).isEqualTo("RELEASED");
    }

    private ReferenceAnalysisResponse response(
            UUID referenceAnalysisId,
            UUID sourceId,
            ReferenceAnalysisStatus status
    ) {
        return new ReferenceAnalysisResponse(
                referenceAnalysisId, sourceId, "reference-individual.v1", "https://youtu.be/short",
                "YOUTUBE", "short", "title", null, status, null, null, null, null);
    }
}
