package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class ReferenceAnalysisPipelineWorkflowIdentityTest {

    private TestWorkflowEnvironment testEnvironment;

    @BeforeEach
    void setUp() {
        testEnvironment = TestWorkflowEnvironment.newInstance();

        Worker lifecycleWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE);
        lifecycleWorker.registerWorkflowImplementationTypes(ReferenceAnalysisPipelineWorkflowImpl.class);

        Worker persistenceWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE);
        persistenceWorker.registerActivitiesImplementations(new StubPersistenceActivities());

        Worker aiWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE);
        aiWorker.registerActivitiesImplementations(new StubAiActivities());

        testEnvironment.start();
    }

    @AfterEach
    void tearDown() {
        testEnvironment.close();
    }

    @Test
    void workflowPassesAuthoritativeIdentityToAiActivityOnFirstAttempt() {
        UUID referenceAnalysisId = UUID.randomUUID();
        UUID sourceId = UUID.randomUUID();
        UUID userId = UUID.randomUUID();
        String workflowId = ReferenceIntelligenceTemporalContract.WORKFLOW_ID_PREFIX + referenceAnalysisId;
        ReferenceAnalysisPipelineRequest request = new ReferenceAnalysisPipelineRequest(
                ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION,
                ReferenceAnalysis.CONTRACT_VERSION_V3,
                referenceAnalysisId,
                sourceId,
                userId,
                source(),
                "identity-fixture-request-hash",
                workflowId);

        ReferenceAnalysisPipelineWorkflow workflow = testEnvironment.getWorkflowClient().newWorkflowStub(
                ReferenceAnalysisPipelineWorkflow.class,
                WorkflowOptions.newBuilder()
                        .setTaskQueue(ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE)
                        .setWorkflowId(workflowId)
                        .build());
        var execution = WorkflowClient.start(workflow::run, request);
        ReferenceAnalysisPipelineResult result = WorkflowStub.fromTyped(workflow)
                .getResult(ReferenceAnalysisPipelineResult.class);

        assertThat(result.status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        Map<String, Object> analysisRequest = StubAiActivities.LAST_ANALYSIS_REQUEST.get();
        assertThat(analysisRequest).isNotNull();
        assertThat(analysisRequest.get("workflowId")).isEqualTo(workflowId);
        assertThat(analysisRequest.get("runId")).isEqualTo(execution.getRunId());
    }

    private Map<String, Object> source() {
        Map<String, Object> source = new LinkedHashMap<>();
        source.put("originalUrl", "https://youtu.be/short");
        source.put("platform", "YOUTUBE");
        source.put("platformVideoId", "short");
        source.put("title", "reference");
        source.put("memo", null);
        source.put("categoryIds", List.of());
        return source;
    }

    private static final class StubAiActivities implements ReferenceAnalysisPipelineWorkflowImpl.ReferenceAnalysisAiActivities {

        private static final AtomicReference<Map<String, Object>> LAST_ANALYSIS_REQUEST = new AtomicReference<>();

        @Override
        public Map<String, Object> fetchReferenceMetadata(Map<String, Object> request) {
            return Map.of("durationSec", 120.0d);
        }

        @Override
        public Map<String, Object> analyzeIndividualReference(Map<String, Object> request) {
            LAST_ANALYSIS_REQUEST.set(new LinkedHashMap<>(request));
            Map<String, Object> privateThumbnail = new LinkedHashMap<>();
            privateThumbnail.put("schemaVersion", "reference-analysis-thumbnail.v1");
            privateThumbnail.put("thumbnailStorageKey", null);
            return Map.of(
                    "schemaVersion", ReferenceIntelligenceTemporalContract.ACTIVITY_RESULT_VERSION,
                    "referenceAnalysisId", request.get("referenceAnalysisId"),
                    "sourceId", request.get("sourceId"),
                    "workflowId", request.get("workflowId"),
                    "runId", request.get("runId"),
                    "applicationAttempt", 1,
                    "result", ReferenceAnalysisV1Fixture.result(),
                    "privateThumbnail", privateThumbnail);
        }
    }

    private static final class StubPersistenceActivities implements ReferenceAnalysisTemporalActivities {

        @Override
        public void markReferenceAnalysisMetadataPending(Map<String, Object> request) {
        }

        @Override
        public ReferenceAnalysisAuthorizationAck authorizeReferenceAnalysis(Map<String, Object> request) {
            return new ReferenceAnalysisAuthorizationAck(
                    ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION,
                    UUID.fromString(request.get("referenceAnalysisId").toString()),
                    UUID.fromString(request.get("sourceId").toString()),
                    "AUTHORIZED", "RESERVED", null, null);
        }

        @Override
        public ReferenceAnalysisPersistenceAck persistReferenceAnalysisResult(Map<String, Object> request) {
            return new ReferenceAnalysisPersistenceAck(
                    ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                    ReferenceAnalysis.CONTRACT_VERSION_V3,
                    UUID.fromString(request.get("referenceAnalysisId").toString()),
                    UUID.fromString(request.get("sourceId").toString()),
                    "APPLIED", "COMPLETED", "COMMITTED",
                    UUID.fromString(request.get("persistenceAckId").toString()), null, null);
        }

        @Override
        public ReferenceAnalysisFailureAck recordReferenceAnalysisFailure(Map<String, Object> request) {
            throw new AssertionError("identity fixture must not enter failure recording");
        }
    }
}
