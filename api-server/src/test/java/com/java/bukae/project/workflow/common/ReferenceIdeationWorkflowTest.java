package com.java.bukae.project.workflow.common;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import io.temporal.client.WorkflowOptions;
import io.temporal.testing.TestWorkflowEnvironment;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.failure.ApplicationFailure;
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

class ReferenceIdeationWorkflowTest {
    private TestWorkflowEnvironment environment;
    private StubActivities activities;

    @BeforeEach
    void setUp() {
        environment = TestWorkflowEnvironment.newInstance();
        activities = new StubActivities();
        Worker lifecycle = environment.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE);
        lifecycle.registerWorkflowImplementationTypes(CommonReferenceAnalysisWorkflowImpl.class);
        Worker persistence = environment.newWorker(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE);
        persistence.registerActivitiesImplementations(activities);
        Worker ai = environment.newWorker(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE);
        ai.registerActivitiesImplementations(activities);
        environment.start();
    }

    @AfterEach
    void tearDown() { environment.close(); }

    @Test
    void ideationBranchUsesExactActivityNameAndPersistsBoundResultOnce() {
        UUID id = UUID.randomUUID();
        List<String> sourceIds = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        Map<String, Object> request = new LinkedHashMap<>();
        request.put("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION);
        request.put("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        request.put("commonAnalysisId", id.toString());
        request.put("referenceIdeationId", id.toString());
        request.put("userId", UUID.randomUUID().toString());
        request.put("sourceIds", sourceIds);
        request.put("sources", List.of(source(sourceIds.get(0)), source(sourceIds.get(1))));
        request.put("idempotencyKey", "reference-ideation:test");
        request.put("requestHash", "request-hash");

        String workflowId = CommonReferenceAnalysisTemporalContract.WORKFLOW_ID_PREFIX + id;
        CommonReferenceAnalysisWorkflow workflow = environment.getWorkflowClient().newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                        .setWorkflowId(workflowId).build());
        Map<String, Object> response = workflow.run(request);

        assertThat(response).containsEntry("resultStatus", "APPLIED");
        assertThat(activities.aiCount.get()).isEqualTo(1);
        assertThat(activities.persistenceCount.get()).isEqualTo(1);
        assertThat(activities.lastAiRequest.get()).containsEntry("schemaVersion", "reference-ideation-input.v1");
        assertThat(activities.lastAiRequest.get()).containsEntry("contractVersion", "reference-ideation.v1");
        assertThat(activities.lastPersistRequest.get()).containsEntry("contractVersion", "reference-ideation.v1");
        assertThat(activities.failureCount.get()).isZero();
        var persistenceSchedules = environment.getWorkflowClient().fetchHistory(workflowId)
                .getHistory().getEventsList().stream()
                .filter(event -> event.hasActivityTaskScheduledEventAttributes())
                .map(event -> event.getActivityTaskScheduledEventAttributes())
                .filter(activity -> CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE
                        .equals(activity.getTaskQueue().getName()))
                .toList();
        assertThat(persistenceSchedules).hasSize(2).allSatisfy(activity -> {
            assertThat(activity.getStartToCloseTimeout().getSeconds()).isEqualTo(120);
            assertThat(activity.getScheduleToCloseTimeout().getSeconds()).isEqualTo(300);
            assertThat(activity.getRetryPolicy().getMaximumAttempts()).isEqualTo(5);
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"KOREAN_NARRATIVE_REQUIRED", "MODEL_OUTPUT_INVALID",
            "PROVIDER_TEMPORARY_ERROR", "PROVIDER_RATE_LIMITED", "UNKNOWN", "WRONG_ID", "REORDERED_SOURCES", "RAW_BUG"})
    void terminalTypedFailurePreservesCodeAndNeverRetriesAi(String code) throws Exception {
        UUID id = UUID.randomUUID();
        List<String> ids = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        Map<String, Object> request = Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                "commonAnalysisId", id.toString(), "referenceIdeationId", id.toString(), "sourceIds", ids,
                "sources", List.of(source(ids.get(0)), source(ids.get(1))));
        activities.failureCode = code;
        String workflowId = CommonReferenceAnalysisTemporalContract.WORKFLOW_ID_PREFIX + id;
        CommonReferenceAnalysisWorkflow workflow = environment.getWorkflowClient().newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                        .setWorkflowId(workflowId).build());
        assertThat(workflow.run(request)).containsEntry("resultStatus", "FAILED");
        assertThat(activities.lastFailureRequest.get()).containsEntry("failure", java.util.Set.of("UNKNOWN", "WRONG_ID", "REORDERED_SOURCES", "RAW_BUG").contains(code) ? "INTERNAL" : code);
        assertThat(activities.aiCount.get()).isEqualTo(1);
        assertThat(activities.failureCount.get()).isEqualTo(1);
        assertThat(activities.persistenceCount.get()).isZero();
        WorkflowReplayer.replayWorkflowExecution(environment.getWorkflowClient().fetchHistory(workflowId),
                CommonReferenceAnalysisWorkflowImpl.class);
    }

    @Test
    void oldIdeationFailureHistoryReplaysWithInternal() throws Exception {
        environment.close();
        environment = TestWorkflowEnvironment.newInstance();
        activities = new StubActivities();
        activities.failureCode = "MODEL_OUTPUT_INVALID";
        environment.newWorker(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                .registerWorkflowImplementationTypes(LegacyIdeationFailureWorkflow.class);
        environment.newWorker(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                .registerActivitiesImplementations(activities);
        environment.newWorker(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE)
                .registerActivitiesImplementations(activities);
        environment.start();
        UUID id = UUID.randomUUID();
        List<String> ids = List.of(UUID.randomUUID().toString(), UUID.randomUUID().toString());
        Map<String, Object> request = Map.of("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1,
                "commonAnalysisId", id.toString(), "referenceIdeationId", id.toString(), "sourceIds", ids,
                "sources", List.of(source(ids.get(0)), source(ids.get(1))));
        String workflowId = CommonReferenceAnalysisTemporalContract.WORKFLOW_ID_PREFIX + id;
        CommonReferenceAnalysisWorkflow workflow = environment.getWorkflowClient().newWorkflowStub(
                CommonReferenceAnalysisWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(CommonReferenceAnalysisTemporalContract.LIFECYCLE_TASK_QUEUE)
                        .setWorkflowId(workflowId).build());
        assertThat(workflow.run(request)).containsEntry("resultStatus", "FAILED");
        assertThat(activities.lastFailureRequest.get()).containsEntry("failure", "INTERNAL");
        WorkflowReplayer.replayWorkflowExecution(environment.getWorkflowClient().fetchHistory(workflowId),
                CommonReferenceAnalysisWorkflowImpl.class);
    }

    public static class LegacyIdeationFailureWorkflow implements CommonReferenceAnalysisWorkflow {
        @Override
        public Map<String, Object> run(Map<String, Object> request) {
            var options = io.temporal.activity.ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                    .setStartToCloseTimeout(java.time.Duration.ofSeconds(120)).build();
            var persistence = io.temporal.workflow.Workflow.newActivityStub(CommonReferenceAnalysisTemporalActivities.class, options);
            var terminal = io.temporal.workflow.Workflow.newActivityStub(ReferenceIdeationTemporalActivities.class, options);
            var ai = io.temporal.workflow.Workflow.newActivityStub(ReferenceIdeationAiActivities.class,
                    io.temporal.activity.ActivityOptions.newBuilder()
                            .setTaskQueue(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE)
                            .setStartToCloseTimeout(java.time.Duration.ofSeconds(1800))
                            .setRetryOptions(io.temporal.common.RetryOptions.newBuilder().setMaximumAttempts(1).build()).build());
            persistence.markCommonReferenceAnalyzing(request);
            Map<String, Object> payload = new LinkedHashMap<>(request);
            payload.put("workflowId", io.temporal.workflow.Workflow.getInfo().getWorkflowId());
            payload.put("runId", io.temporal.workflow.Workflow.getInfo().getRunId());
            try { ai.analyzeReferenceIdeation(payload); }
            catch (Exception ignored) {
                payload.put("failure", "INTERNAL");
                terminal.recordReferenceIdeationFailure(payload);
            }
            return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION,
                    "commonAnalysisId", UUID.fromString(String.valueOf(request.get("commonAnalysisId"))), "resultStatus", "FAILED");
        }
    }

    private static Map<String, Object> source(String sourceId) {
        return Map.of("sourceId", sourceId, "referenceAnalysisId", UUID.randomUUID().toString(),
                "videoSummary", Map.of("content", "콘텐츠", "flow", "흐름",
                        "threeLineSummary", List.of("첫째", "둘째", "셋째")));
    }

    private static final class StubActivities
            implements CommonReferenceAnalysisTemporalActivities, ReferenceIdeationTemporalActivities, ReferenceIdeationAiActivities {
        private String failureCode;
        private final AtomicReference<Map<String, Object>> lastFailureRequest = new AtomicReference<>();
        private final AtomicInteger aiCount = new AtomicInteger();
        private final AtomicInteger persistenceCount = new AtomicInteger();
        private final AtomicInteger failureCount = new AtomicInteger();
        private final AtomicReference<Map<String, Object>> lastAiRequest = new AtomicReference<>();
        private final AtomicReference<Map<String, Object>> lastPersistRequest = new AtomicReference<>();

        @Override public void markCommonReferenceAnalyzing(Map<String, Object> request) { }

        @Override
        public Map<String, Object> analyzeReferenceIdeation(Map<String, Object> request) {
            aiCount.incrementAndGet();
            lastAiRequest.set(new LinkedHashMap<>(request));
            if ("RAW_BUG".equals(failureCode)) throw new IllegalStateException("MODEL_OUTPUT_INVALID");
            if (failureCode != null) {
                Map<String, Object> details = new LinkedHashMap<>(request);
                details.keySet().retainAll(java.util.Set.of("referenceIdeationId", "sourceIds", "workflowId", "runId"));
                details.put("schemaVersion", "reference-ideation.activity-error.v1");
                details.put("code", java.util.Set.of("WRONG_ID", "REORDERED_SOURCES").contains(failureCode) ? "MODEL_OUTPUT_INVALID" : failureCode);
                if ("WRONG_ID".equals(failureCode)) details.put("referenceIdeationId", UUID.randomUUID().toString());
                if ("REORDERED_SOURCES".equals(failureCode)) {
                    List<?> ids = (List<?>) request.get("sourceIds");
                    details.put("sourceIds", List.of(ids.get(1), ids.get(0)));
                }
                details.put("retryable", false);
                details.put("applicationAttempt", 1);
                details.put("stage", "VALIDATION");
                throw ApplicationFailure.newNonRetryableFailure("vendor secret", "ReferenceIdeationFailure", details);
            }
            return envelope(request);
        }

        @Override
        public CommonReferenceAnalysisPersistenceAck persistReferenceIdeationResult(Map<String, Object> request) {
            persistenceCount.incrementAndGet();
            lastPersistRequest.set(new LinkedHashMap<>(request));
            return ack(request, CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1, "APPLIED");
        }

        @Override
        public CommonReferenceAnalysisFailureAck recordReferenceIdeationFailure(Map<String, Object> request) {
            failureCount.incrementAndGet();
            lastFailureRequest.set(new LinkedHashMap<>(request));
            return new CommonReferenceAnalysisFailureAck(CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION,
                    UUID.fromString(String.valueOf(request.get("commonAnalysisId"))), "FAILED", "FAILED",
                    LocalDateTime.now(), null, null);
        }

        private static CommonReferenceAnalysisPersistenceAck ack(Map<String, Object> request, String contract, String status) {
            return new CommonReferenceAnalysisPersistenceAck(CommonReferenceAnalysisTemporalContract.PERSISTENCE_ACK_VERSION,
                    contract, UUID.fromString(String.valueOf(request.get("commonAnalysisId"))), status, "COMPLETED",
                    UUID.randomUUID(), LocalDateTime.now(), null, null);
        }

        private static Map<String, Object> envelope(Map<String, Object> request) {
            List<?> ids = (List<?>) request.get("sourceIds");
            Map<String, Object> result = new LinkedHashMap<>();
            result.put("schemaVersion", "reference-ideation.v1");
            result.put("ideas", List.of(transfer((String) ids.get(0), (String) ids.get(1)),
                    transfer((String) ids.get(1), (String) ids.get(0)), framework(), format()));
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("schemaVersion", "reference-ideation-activity-result.v1");
            envelope.put("contractVersion", "reference-ideation.v1");
            envelope.put("referenceIdeationId", request.get("referenceIdeationId"));
            envelope.put("sourceIds", ids);
            envelope.put("workflowId", request.get("workflowId"));
            envelope.put("runId", request.get("runId"));
            envelope.put("applicationAttempt", 1);
            envelope.put("result", result);
            return envelope;
        }

        private static Map<String, Object> transfer(String topic, String style) {
            return Map.of("type", "TOPIC_STYLE_TRANSFER", "topicSourceId", topic, "styleSourceId", style,
                    "title", "제목", "direction", "방향", "explanation", "설명", "productionExample", "제작",
                    "hookExample", "후킹", "derivationSummary", "도출");
        }
        private static Map<String, Object> framework() {
            return Map.of("type", "FRAMEWORK_APPLICATION", "title", "프레임", "direction", "방향",
                    "frameworkExplanation", "설명", "sourceApplications", Map.of("a", "A", "b", "B"),
                    "expansionExplanation", "확장", "expansionExample", "예시",
                    "contentExample", Map.of("title", "콘텐츠", "developmentExplanation", "전개"),
                    "derivationSummary", "도출");
        }
        private static Map<String, Object> format() {
            return Map.of("type", "FORMAT_CREATION", "title", "포맷", "direction", "방향",
                    "sourcePrincipleExplanation", "원리", "newFormatExplanation", "새 포맷",
                    "applicationExamples", List.of("1", "2", "3", "4"), "sharedDevelopmentExplanation", "공통",
                    "hookExample", "후킹", "derivationSummary", "도출");
        }
    }
}
