package com.java.bukae.project.workflow;

import com.java.bukae.project.dto.response.ReferenceAnalysisResponse;
import com.java.bukae.project.ReferenceAnalysisV3Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import com.java.bukae.project.service.ReferenceDurationContractException;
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
import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ReferenceTemporalActivitiesTest {

    @Mock
    private ReferenceIntelligenceService referenceIntelligenceService;

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.NullSource
    @org.junit.jupiter.params.provider.ValueSource(strings = {"  Original title\n#tag  "})
    void authorizeActivity_delegatesMetadataAndReturnsAdmittedAck(String sourceText) {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(referenceIntelligenceService.authorizeAfterMetadata(
                eq(userId), eq(referenceAnalysisId), eq(BigDecimal.valueOf(120).setScale(3)), eq(List.of()), eq(sourceText), eq(null)))
                .thenReturn(response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.ANALYZING));

        Map<String, Object> metadata = new java.util.LinkedHashMap<>();
        metadata.put("durationSec", 120.0d);
        if (sourceText != null) metadata.put("sourceText", sourceText);
        ReferenceAnalysisAuthorizationAck ack = activities.authorizeReferenceAnalysis(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "stage", "AUTHORIZATION",
                "metadata", metadata,
                "timecodes", List.of()));

        verify(referenceIntelligenceService).authorizeAfterMetadata(
                userId, referenceAnalysisId, BigDecimal.valueOf(120).setScale(3), List.of(), sourceText, null);
        assertThat(ack.schemaVersion()).isEqualTo(ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION);
        assertThat(ack.status()).isEqualTo("AUTHORIZED");
        assertThat(ack.accessStatus()).isEqualTo("ADMITTED");
    }

    @Test
    void authorizeActivityForwardsOptionalSnapshotToExistingAuthorizationBoundary() {
        var activities = new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID id = UUID.randomUUID(), source = UUID.randomUUID(), owner = UUID.randomUUID();
        var snapshot = Map.of("schemaVersion", "reference-source-metadata.v1", "collectedAt", "2026-10-27T01:00:00Z", "viewCount", 0);
        when(referenceIntelligenceService.authorizeAfterMetadata(owner, id, new BigDecimal("120.000"), List.of(), null, snapshot))
                .thenReturn(response(id, source, ReferenceAnalysisStatus.ANALYZING));
        activities.authorizeReferenceAnalysis(Map.of("schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION,
                "referenceAnalysisId", id, "sourceId", source, "userId", owner, "stage", "AUTHORIZATION",
                "metadata", Map.of("durationSec", 120, "sourceMetadata", snapshot), "timecodes", List.of()));
        verify(referenceIntelligenceService).authorizeAfterMetadata(owner, id, new BigDecimal("120.000"), List.of(), null, snapshot);
    }

    @Test
    void authorizeActivityRecordsDurationFailureAndFailsAdmission() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(referenceIntelligenceService.recordFailureOutcome(
                eq(userId), eq(referenceAnalysisId), eq(ReferenceFailure.DURATION_CONTRACT_INVALID)))
                .thenReturn(new com.java.bukae.project.service.ReferenceIntelligenceService.ReferenceFailureOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.FAILED), "FAILED"));

        ReferenceAnalysisAuthorizationAck ack = activities.authorizeReferenceAnalysis(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION,
                "referenceAnalysisId", referenceAnalysisId, "sourceId", sourceId, "userId", userId,
                "stage", "AUTHORIZATION", "metadata", Map.of("durationSec", 181.0d), "timecodes", List.of()));

        verify(referenceIntelligenceService, never()).authorizeAfterMetadata(
                eq(userId), eq(referenceAnalysisId), eq(new BigDecimal("181.000")), eq(List.of()), eq(null), eq(null));
        assertThat(ack.status()).isEqualTo("TERMINAL");
        assertThat(ack.accessStatus()).isEqualTo("TERMINAL");
    }

    @Test
    void persistenceActivity_returnsCommitAckBeforeWorkflowCanExposeCompleted() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID persistenceAckId = UUID.randomUUID();
        Map<String, Object> result = ReferenceAnalysisV3Fixture.result();
        when(referenceIntelligenceService.persistIndividualResultOutcome(
                eq(userId), eq(referenceAnalysisId), eq(result),
                eq(List.of()), eq(persistenceAckId), eq(null)))
                .thenReturn(new ReferenceIntelligenceService.ReferencePersistenceOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.COMPLETED), "COMPLETED"));

        Map<String, Object> activityResult = wrapper(
                referenceAnalysisId, sourceId, result);
        assertThat(activityResult).containsOnlyKeys(
                "schemaVersion", "contractVersion", "referenceAnalysisId", "sourceId", "workflowId", "runId",
                "applicationAttempt", "durationSec", "result", "privateThumbnail");
        @SuppressWarnings("unchecked")
        Map<String, Object> embeddedResult = (Map<String, Object>) activityResult.get("result");
        assertThat(embeddedResult).containsOnlyKeys(
                "schemaVersion", "videoSummary", "transcriptSegments", "scenes", "frameworkStages");

        ReferenceAnalysisPersistenceAck ack = activities.persistReferenceAnalysisResult(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION,
                "contractVersion", "reference_analysis.v3",
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "persistenceAckId", persistenceAckId,
                "stage", "PERSISTENCE",
                "result", activityResult,
                "timecodes", List.of()));

        verify(referenceIntelligenceService).persistIndividualResultOutcome(
                userId, referenceAnalysisId, result,
                List.of(), persistenceAckId, null);
        assertThat(ack.status()).isEqualTo("APPLIED");
        assertThat(ack.resultStatus()).isEqualTo("COMPLETED");
        assertThat(ack.accessStatus()).isEqualTo("COMPLETED");
        assertThat(ack.persistenceAckId()).isEqualTo(persistenceAckId);
    }

    @Test
    void persistenceActivity_rejectsNonCanonicalOuterDurationBeforePersistence() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        UUID persistenceAckId = UUID.randomUUID();
        when(referenceIntelligenceService.recordFailureOutcome(
                eq(userId), eq(referenceAnalysisId), eq(ReferenceFailure.DURATION_CONTRACT_INVALID)))
                .thenReturn(new ReferenceIntelligenceService.ReferenceFailureOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.FAILED), "FAILED"));

        Map<String, Object> invalidWrapper = new java.util.LinkedHashMap<>(wrapper(
                referenceAnalysisId, sourceId, ReferenceAnalysisV3Fixture.result()));
        invalidWrapper.put("durationSec", new BigDecimal("120.0001"));

        ReferenceAnalysisPersistenceAck ack = activities.persistReferenceAnalysisResult(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION,
                "contractVersion", ReferenceAnalysis.CONTRACT_VERSION_V3,
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "userId", userId,
                "persistenceAckId", persistenceAckId,
                "stage", "PERSISTENCE",
                "result", invalidWrapper,
                "timecodes", List.of()));

        assertThat(ack.status()).isEqualTo("TERMINAL");
        assertThat(ack.error()).isEqualTo(ReferenceDurationContractException.PUBLIC_CODE);
        org.mockito.Mockito.verify(referenceIntelligenceService).recordFailureOutcome(
                userId, referenceAnalysisId, ReferenceFailure.DURATION_CONTRACT_INVALID);
        org.mockito.Mockito.verify(referenceIntelligenceService, org.mockito.Mockito.never())
                .persistIndividualResultOutcome(
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value = ReferenceFailure.class,
            names = {"SOURCE_AGE_RESTRICTED", "SOURCE_ACCESS_RESTRICTED", "KOREAN_NARRATIVE_REQUIRED",
                    "MODEL_OUTPUT_INVALID", "PROVIDER_TEMPORARY_ERROR", "PROVIDER_RATE_LIMITED", "INVALID_INPUT",
                    "UNSUPPORTED_PLATFORM", "METADATA_UNAVAILABLE", "DURATION_EXCEEDED", "DURATION_CONTRACT_INVALID"})
    void failureActivityPersistsRestrictionIgnoringVendorDescription(ReferenceFailure failure) {
        var activities = new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID analysisId = UUID.randomUUID(), sourceId = UUID.randomUUID(), userId = UUID.randomUUID();
        when(referenceIntelligenceService.recordFailureOutcome(userId, analysisId, failure))
                .thenReturn(new ReferenceIntelligenceService.ReferenceFailureOutcome(
                        response(analysisId, sourceId, ReferenceAnalysisStatus.FAILED), "FAILED"));
        var ack = activities.recordReferenceAnalysisFailure(Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION,
                "referenceAnalysisId", analysisId, "sourceId", sourceId, "userId", userId,
                "attempt", 2, "stage", "MATERIALIZATION",
                "failure", Map.of("code", failure.name(), "message", "vendor secret", "retryable", false)));
        verify(referenceIntelligenceService).recordFailureOutcome(userId, analysisId, failure);
        assertThat(ack.resultStatus()).isEqualTo("FAILED");
    }

    @Test
    void failureActivity_mapsUnknownFailureToInternalAndReturnsTerminalFailureAck() {
        ReferenceAnalysisTemporalActivitiesImpl activities =
                new ReferenceAnalysisTemporalActivitiesImpl(referenceIntelligenceService);
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        when(referenceIntelligenceService.recordFailureOutcome(
                userId, referenceAnalysisId, ReferenceFailure.INTERNAL))
                .thenReturn(new ReferenceIntelligenceService.ReferenceFailureOutcome(
                        response(referenceAnalysisId, sourceId, ReferenceAnalysisStatus.FAILED), "FAILED"));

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
        assertThat(ack.accessStatus()).isEqualTo("FAILED");
    }

    private ReferenceAnalysisResponse response(
            UUID referenceAnalysisId,
            UUID sourceId,
            ReferenceAnalysisStatus status
    ) {
        return new ReferenceAnalysisResponse(
                ReferenceAnalysisResponse.SCHEMA_VERSION, referenceAnalysisId, sourceId, "https://youtu.be/short",
                "YOUTUBE", "short", BigDecimal.valueOf(120), "title", null, status, null, null, null, null);
    }

    private Map<String, Object> wrapper(UUID referenceAnalysisId, UUID sourceId, Map<String, Object> result) {
        Map<String, Object> privateThumbnail = new java.util.LinkedHashMap<>();
        privateThumbnail.put("schemaVersion", "reference-analysis-thumbnail.v1");
        privateThumbnail.put("thumbnailStorageKey", null);
        return Map.of(
                "schemaVersion", ReferenceIntelligenceTemporalContract.ACTIVITY_RESULT_VERSION,
                "contractVersion", "reference_analysis.v3",
                "referenceAnalysisId", referenceAnalysisId,
                "sourceId", sourceId,
                "workflowId", "reference-analysis:" + referenceAnalysisId,
                "runId", "run-1",
                "applicationAttempt", 1,
                "durationSec", new BigDecimal("120.000"),
                "result", result,
                "privateThumbnail", privateThumbnail);
    }
}
