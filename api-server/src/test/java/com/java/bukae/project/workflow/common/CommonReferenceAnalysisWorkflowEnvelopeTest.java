package com.java.bukae.project.workflow.common;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.worker.Worker;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CommonReferenceAnalysisWorkflowEnvelopeTest {

    private TestWorkflowEnvironment environment;
    private StubPersistence persistence;
    private StubAi ai;

    @BeforeEach
    void setUp() {
        environment = TestWorkflowEnvironment.newInstance();
        persistence = new StubPersistence();
        ai = new StubAi();
        Worker lifecycle = environment.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE);
        lifecycle.registerWorkflowImplementationTypes(CommonReferenceAnalysisWorkflowImpl.class);
        Worker persistenceWorker = environment.newWorker(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE);
        persistenceWorker.registerActivitiesImplementations(persistence);
        Worker aiWorker = environment.newWorker(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE);
        aiWorker.registerActivitiesImplementations(ai);
        environment.start();
    }

    @AfterEach
    void tearDown() {
        environment.close();
    }

    @Test
    void versionOneUnwrapsTheFrozenAiEnvelopeBeforePersistence() {
        UUID commonId = UUID.randomUUID();
        List<String> sourceIds = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        Map<String, Object> nested = canonicalResult(sourceIds);
        ai.responseFactory = request -> envelope(request, nested);

        Map<String, Object> response = run(commonId, sourceIds);

        assertThat(response).containsEntry("resultStatus", "APPLIED");
        assertThat(persistence.persistCount.get()).isEqualTo(1);
        assertThat(persistence.persistRequest.get().get("result")).isEqualTo(nested);
        assertThat(persistence.failureCount.get()).isZero();
    }

    @Test
    void malformedEnvelopeDoesNotPersistAndRecordsOneInternalFailure() {
        UUID commonId = UUID.randomUUID();
        List<String> sourceIds = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        ai.responseFactory = request -> Map.of("schemaVersion", "wrong");

        Map<String, Object> response = run(commonId, sourceIds);

        assertThat(response).containsEntry("resultStatus", "FAILED");
        assertThat(persistence.persistCount.get()).isZero();
        assertThat(persistence.failureCount.get()).isEqualTo(1);
        assertThat(persistence.failureRequest.get()).containsEntry("failure", "INTERNAL");
    }

    private Map<String, Object> run(UUID commonId, List<String> sourceIds) {
        String workflowId = CommonReferenceAnalysisTemporalContract.WORKFLOW_ID_PREFIX + commonId;
        CommonReferenceAnalysisWorkflow workflow = environment.getWorkflowClient().newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                        .setWorkflowId(workflowId).build());
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION);
        request.put("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_V3);
        request.put("commonAnalysisId", commonId.toString());
        request.put("userId", UUID.randomUUID().toString());
        request.put("sourceIds", sourceIds);
        request.put("leaves", leaves(sourceIds));
        request.put("idempotencyKey", "workflow-envelope-test");
        request.put("requestHash", "request-hash");
        request.put("plan", null);
        return workflow.run(request);
    }

    private static Map<String, Object> envelope(Map<String, Object> request, Map<String, Object> nested) {
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("schemaVersion", CommonReferenceAnalysisTemporalContract.AI_ACTIVITY_RESULT_VERSION);
        envelope.put("contractVersion", CommonReferenceAnalysisTemporalContract.INPUT_CONTRACT_VERSION);
        envelope.put("commonAnalysisId", request.get("commonAnalysisId"));
        envelope.put("sourceIds", request.get("sourceIds"));
        envelope.put("workflowId", request.get("workflowId"));
        envelope.put("runId", request.get("runId"));
        envelope.put("applicationAttempt", 1);
        envelope.put("result", nested);
        return envelope;
    }

    private static Map<String, Object> canonicalResult(List<String> sourceIds) {
        return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.RAW_RESULT_VERSION,
                "sourceIds", sourceIds, "insights", List.of());
    }

    private static List<Map<String, Object>> leaves(List<String> sourceIds) {
        return sourceIds.stream().map(sourceId -> Map.<String, Object>of("sourceId", sourceId)).toList();
    }

    private static final class StubAi implements CommonReferenceAnalysisWorkflowImpl.CommonReferenceAiActivities {
        private java.util.function.Function<Map<String, Object>, Map<String, Object>> responseFactory;

        @Override
        public Map<String, Object> analyzeCommonReference(Map<String, Object> request) {
            return responseFactory.apply(request);
        }
    }

    private static final class StubPersistence implements CommonReferenceAnalysisTemporalActivities {
        private final AtomicReference<Map<String, Object>> persistRequest = new AtomicReference<>();
        private final AtomicReference<Map<String, Object>> failureRequest = new AtomicReference<>();
        private final AtomicInteger persistCount = new AtomicInteger();
        private final AtomicInteger failureCount = new AtomicInteger();

        @Override public void markCommonReferenceAnalyzing(Map<String, Object> request) { }

        @Override
        public CommonReferenceAnalysisPersistenceAck persistCommonReferenceResult(Map<String, Object> request) {
            persistCount.incrementAndGet();
            persistRequest.set(new LinkedHashMap<>(request));
            return new CommonReferenceAnalysisPersistenceAck(
                    CommonReferenceAnalysisTemporalContract.PERSISTENCE_ACK_VERSION,
                    CommonReferenceAnalysis.CONTRACT_VERSION_V3,
                    UUID.fromString(String.valueOf(request.get("commonAnalysisId"))), "APPLIED", "NOT_APPLICABLE",
                    UUID.randomUUID(), LocalDateTime.now(), null, null);
        }

        @Override
        public CommonReferenceAnalysisFailureAck recordCommonReferenceFailure(Map<String, Object> request) {
            failureCount.incrementAndGet();
            failureRequest.set(new LinkedHashMap<>(request));
            return new CommonReferenceAnalysisFailureAck(
                    CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION,
                    UUID.fromString(String.valueOf(request.get("commonAnalysisId"))), "FAILED", "NOT_APPLICABLE",
                    LocalDateTime.now(), null, null);
        }
    }
}
