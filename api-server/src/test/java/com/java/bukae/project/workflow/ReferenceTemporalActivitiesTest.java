package com.java.bukae.project.workflow;

import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.ReferenceAnalysisV1Fixture;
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
                "stage", "AUTHORIZATION",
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
        when(referenceIntelligenceService.persistIndividualResultOutcome(
                eq(userId), eq(referenceAnalysisId), eq(ReferenceAnalysisV1Fixture.result()),
                eq(List.of()), eq(persistenceAckId), eq(null)))
                .thenReturn(new ReferenceIntelligenceService.ReferencePersistenceOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.COMPLETED), "COMMITTED"));

        Map<String, Object> activityResult = wrapper(referenceAnalysisId, sourceId);
        assertThat(activityResult).containsOnlyKeys(
                "schemaVersion", "referenceAnalysisId", "sourceId", "workflowId", "runId",
                "applicationAttempt", "result", "privateThumbnail");
        @SuppressWarnings("unchecked")
        Map<String, Object> embeddedResult = (Map<String, Object>) activityResult.get("result");
        assertThat(embeddedResult).containsOnlyKeys(
                "schemaVersion", "videoSummary", "transcriptSegments", "frameworkStages",
                "overallStyle", "exportPrompt");

        ReferenceAnalysisPersistenceAck ack = activities.persistReferenceAnalysisResult(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "persistenceAckId", persistenceAckId,
                "stage", "PERSISTENCE",
                "result", activityResult,
                "timecodes", List.of()));

        verify(referenceIntelligenceService).persistIndividualResultOutcome(
                userId, referenceAnalysisId, ReferenceAnalysisV1Fixture.result(),
                List.of(), persistenceAckId, null);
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
        when(referenceIntelligenceService.recordFailureOutcome(
                userId, referenceAnalysisId, ReferenceFailure.INTERNAL))
                .thenReturn(new ReferenceIntelligenceService.ReferenceFailureOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.FAILED), "RELEASED"));

        ReferenceAnalysisFailureAck ack = activities.recordReferenceAnalysisFailure(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "attempt", 1,
                "stage", "INTERNAL",
                "failure", Map.of("code", "UNKNOWN_FAILURE", "message", "ignored", "retryable", false)));

        verify(referenceIntelligenceService).recordFailureOutcome(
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
                ReferenceAnalysisResponse.SCHEMA_VERSION, referenceAnalysisId, sourceId, "https://youtu.be/short",
                "YOUTUBE", "short", "title", null, status, null, null, null, null);
    }

    private Map<String, Object> wrapper(UUID referenceAnalysisId, UUID sourceId) {
        Map<String, Object> privateThumbnail = new java.util.LinkedHashMap<>();
        privateThumbnail.put("schemaVersion", "reference-analysis-thumbnail.v1");
        privateThumbnail.put("thumbnailStorageKey", null);
        return Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.ACTIVITY_RESULT_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "workflowId", "reference-analysis:" + referenceAnalysisId,
                "runId", "run-1",
                "applicationAttempt", 1,
                "result", ReferenceAnalysisV1Fixture.result(),
                "privateThumbnail", privateThumbnail);
    }
}
