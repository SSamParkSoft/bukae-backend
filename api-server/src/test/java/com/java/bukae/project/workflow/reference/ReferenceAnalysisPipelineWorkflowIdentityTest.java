package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.ReferenceAnalysisV1Fixture;
import com.java.bukae.project.entity.ReferenceAnalysis;
import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import io.temporal.client.WorkflowClient;
import io.temporal.client.WorkflowOptions;
import io.temporal.client.WorkflowStub;
import io.temporal.client.WorkflowFailedException;
import io.temporal.activity.Activity;
import io.temporal.testing.WorkflowReplayer;
import io.temporal.failure.ApplicationFailure;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReferenceAnalysisPipelineWorkflowIdentityTest {

    private TestWorkflowEnvironment testEnvironment;

    @BeforeEach
    void setUp() {
        StubAiActivities.LAST_ANALYSIS_REQUEST.set(null);
        StubAiActivities.LAST_METADATA_REQUEST.set(null);
        StubAiActivities.LAST_CLEANUP_REQUEST.set(null);
        StubPersistenceActivities.LAST_AUTHORIZATION.set(null);
        StubPersistenceActivities.rejectAuthorization = false;
        StubAiActivities.prepared = false;
        StubAiActivities.sourceText = null;
        StubAiActivities.failAnalysis = false;
        StubAiActivities.failureCode = null;
        StubAiActivities.failureAtMetadata = false;
        StubAiActivities.malformedDetails = false;
        StubAiActivities.legacyDurationDetails = false;
        StubPersistenceActivities.LAST_FAILURE.set(null);
        StubAiActivities.failCleanup = false;
        StubAiActivities.blockAnalysis = false;
        StubAiActivities.analysisStarted = new CountDownLatch(1);
        StubAiActivities.analysisDrained = false;
        testEnvironment = TestWorkflowEnvironment.newInstance();

        Worker lifecycleWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE);
        lifecycleWorker.registerWorkflowImplementationTypes(ReferenceAnalysisPipelineWorkflowImpl.class);

        Worker persistenceWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE);
        persistenceWorker.registerActivitiesImplementations(new StubPersistenceActivities());

        Worker aiWorker = testEnvironment.newWorker(
                ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE);
        aiWorker.registerActivitiesImplementations(new StubAiActivities(), new StubCleanupActivities());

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

    @ParameterizedTest
    @ValueSource(strings = {"INSTAGRAM", "TIKTOK"})
    void preparedSourceIsForwardedWithoutPersistingTransportMetadata(String platform) throws Exception {
        StubAiActivities.prepared = true;
        var workflow = workflow(platform);
        var result = workflow.run(request(platform));
        assertThat(result.status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        assertThat(StubAiActivities.LAST_METADATA_REQUEST.get()).containsEntry("includePreparedSource", true);
        assertThat(((Map<?, ?>) StubPersistenceActivities.LAST_AUTHORIZATION.get().get("metadata"))
                .containsKey("preparedSource")).isFalse();
        assertThat(StubAiActivities.LAST_ANALYSIS_REQUEST.get().get("preparedSource"))
                .isEqualTo(StubAiActivities.LAST_CLEANUP_REQUEST.get().get("preparedSource"));
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).containsEntry("platform", platform);
        WorkflowReplayer.replayWorkflowExecution(
                testEnvironment.getWorkflowClient().fetchHistory(WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId()),
                ReferenceAnalysisPipelineWorkflowImpl.class);
    }

    @Test
    void absentArtifactDoesNotScheduleCleanup() {
        var workflow = workflow("YOUTUBE");
        workflow.run(request("YOUTUBE"));
        var history = testEnvironment.getWorkflowClient().fetchHistory(
                WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId());
        var analysisSchedule = history.getHistory().getEventsList().stream()
                .filter(event -> event.hasActivityTaskScheduledEventAttributes()
                        && event.getActivityTaskScheduledEventAttributes().getActivityType().getName()
                        .equals(ReferenceIntelligenceTemporalContract.ANALYZE_INDIVIDUAL_REFERENCE))
                .findFirst().orElseThrow().getActivityTaskScheduledEventAttributes();
        assertThat(analysisSchedule.getHeartbeatTimeout().getSeconds()).isZero();
        var persistenceSchedules = history.getHistory().getEventsList().stream()
                .filter(event -> event.hasActivityTaskScheduledEventAttributes())
                .map(event -> event.getActivityTaskScheduledEventAttributes())
                .filter(activity -> ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE
                        .equals(activity.getTaskQueue().getName()))
                .toList();
        assertThat(persistenceSchedules).isNotEmpty().allSatisfy(activity -> {
            assertThat(activity.getStartToCloseTimeout().getSeconds()).isEqualTo(120);
            assertThat(activity.getScheduleToCloseTimeout().getSeconds()).isEqualTo(300);
            assertThat(activity.getRetryPolicy().getMaximumAttempts()).isEqualTo(5);
        });
        assertThat(StubAiActivities.LAST_ANALYSIS_REQUEST.get()).doesNotContainKey("preparedSource");
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).isNull();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"SOURCE_AGE_RESTRICTED,true", "SOURCE_ACCESS_RESTRICTED,true",
            "SOURCE_AGE_RESTRICTED,false", "SOURCE_ACCESS_RESTRICTED,false",
            "KOREAN_NARRATIVE_REQUIRED,false", "MODEL_OUTPUT_INVALID,false", "PROVIDER_TEMPORARY_ERROR,false",
            "PROVIDER_RATE_LIMITED,false", "INVALID_INPUT,true", "UNSUPPORTED_PLATFORM,true",
            "METADATA_UNAVAILABLE,true", "DURATION_EXCEEDED,true", "DURATION_CONTRACT_INVALID,true"})
    void typedRestrictionAcrossMetadataAndAnalysis(String code, boolean metadata) throws Exception {
        StubAiActivities.failureCode = code;
        StubAiActivities.failureAtMetadata = metadata;
        var workflow = workflow("YOUTUBE");
        var result = workflow.run(request("YOUTUBE"));
        assertThat(result.status()).isEqualTo(ReferenceAnalysisStatus.FAILED);
        assertThat(result.failure()).isEqualTo(com.java.bukae.project.entity.ReferenceFailure.valueOf(code));
        var failureRequest = StubPersistenceActivities.LAST_FAILURE.get();
        assertThat(failureRequest).containsEntry("stage", "MATERIALIZATION").containsEntry("attempt", 1);
        var failure = (Map<?, ?>) failureRequest.get("failure");
        assertThat(failure.get("code")).isEqualTo(code);
        assertThat(failure.get("retryable")).isEqualTo(false);
        assertThat(failure.get("message").toString()).doesNotContain("vendor", "secret");
        assertThat(StubAiActivities.LAST_ANALYSIS_REQUEST.get() == null).isEqualTo(metadata);
        WorkflowReplayer.replayWorkflowExecution(testEnvironment.getWorkflowClient().fetchHistory(
                WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId()), ReferenceAnalysisPipelineWorkflowImpl.class);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(strings = {"INVALID_INPUT", "UNSUPPORTED_PLATFORM",
            "METADATA_UNAVAILABLE", "DURATION_EXCEEDED", "REFERENCE_DURATION_CONTRACT_INVALID"})
    void existingMetadataEnvelopePreservesKnownCode(String code) {
        StubAiActivities.failureCode = code;
        StubAiActivities.failureAtMetadata = true;
        StubAiActivities.legacyDurationDetails = true;
        assertThat(workflow("YOUTUBE").run(request("YOUTUBE")).failure().name())
                .isEqualTo("REFERENCE_DURATION_CONTRACT_INVALID".equals(code) ? "DURATION_CONTRACT_INVALID" : code);
    }

    @Test
    void sourceMaterializationLegacyEnvelopePreservesUnavailableAtAnalysis() throws Exception {
        StubAiActivities.failureCode = "SOURCE_UNAVAILABLE";
        StubAiActivities.legacyDurationDetails = true;
        var workflow = workflow("YOUTUBE");
        assertThat(workflow.run(request("YOUTUBE")).failure())
                .isEqualTo(com.java.bukae.project.entity.ReferenceFailure.SOURCE_UNAVAILABLE);
        assertThat(StubAiActivities.LAST_ANALYSIS_REQUEST.get()).isNotNull();
        Map<?, ?> failure = (Map<?, ?>) StubPersistenceActivities.LAST_FAILURE.get().get("failure");
        assertThat(failure.get("code")).isEqualTo("SOURCE_UNAVAILABLE");
        assertThat(failure.get("retryable")).isEqualTo(false);
        WorkflowReplayer.replayWorkflowExecution(testEnvironment.getWorkflowClient().fetchHistory(
                WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId()), ReferenceAnalysisPipelineWorkflowImpl.class);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"UNKNOWN_RESTRICTION,false", "SOURCE_AGE_RESTRICTED,true"})
    void unknownAndMalformedDetailsStayInternal(String code, boolean malformed) {
        StubAiActivities.failureCode = code;
        StubAiActivities.failureAtMetadata = true;
        StubAiActivities.malformedDetails = malformed;
        assertThat(workflow("YOUTUBE").run(request("YOUTUBE")).failure())
                .isEqualTo(com.java.bukae.project.entity.ReferenceFailure.INTERNAL);
        assertThat(StubPersistenceActivities.LAST_FAILURE.get().get("failure").toString())
                .doesNotContain("vendor", "secret", code);
    }

    @Test
    void failedAnalysisStillCleansPreparedSource() {
        StubAiActivities.prepared = true;
        StubAiActivities.failAnalysis = true;
        assertThat(workflow("TIKTOK").run(request("TIKTOK")).status()).isEqualTo(ReferenceAnalysisStatus.FAILED);
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).isNotNull();
    }

    @Test
    void rejectedAuthorizationCleansArtifactWithoutStartingAnalysis() {
        StubAiActivities.prepared = true;
        StubPersistenceActivities.rejectAuthorization = true;
        assertThat(workflow("TIKTOK").run(request("TIKTOK")).status()).isEqualTo(ReferenceAnalysisStatus.FAILED);
        assertThat(StubAiActivities.LAST_ANALYSIS_REQUEST.get()).isNull();
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).isNotNull();
    }

    @Test
    void cleanupFailureDoesNotReplaceSuccessfulResult() {
        StubAiActivities.prepared = true;
        StubAiActivities.failCleanup = true;
        assertThat(workflow("TIKTOK").run(request("TIKTOK")).status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
    }

    @Test
    void cancellationWaitsForAnalysisToDrainBeforeDetachedCleanup() throws Exception {
        StubAiActivities.prepared = true;
        StubAiActivities.blockAnalysis = true;
        var workflow = workflow("TIKTOK");
        WorkflowClient.start(workflow::run, request("TIKTOK"));
        assertThat(StubAiActivities.analysisStarted.await(10, TimeUnit.SECONDS)).isTrue();
        var stub = WorkflowStub.fromTyped(workflow);
        stub.cancel();
        assertThatThrownBy(() -> stub.getResult(ReferenceAnalysisPipelineResult.class))
                .isInstanceOf(WorkflowFailedException.class);
        assertThat(StubAiActivities.analysisDrained).isTrue();
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).isNotNull();
    }

    @Test
    void sourceTextIsOptedInAndForwardedWithoutUsingRequestTitle() {
        String original = "  Original #tag\nsecond line  ";
        StubAiActivities.sourceText = original;
        assertThat(workflow("YOUTUBE").run(request("YOUTUBE")).status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        assertThat(StubAiActivities.LAST_METADATA_REQUEST.get()).containsEntry("includeSourceText", true);
        assertThat(((Map<?, ?>) StubAiActivities.LAST_ANALYSIS_REQUEST.get().get("source")).get("sourceText"))
                .isEqualTo(original);
        assertThat(((Map<?, ?>) StubPersistenceActivities.LAST_AUTHORIZATION.get().get("metadata")).get("sourceText"))
                .isEqualTo(original);
    }

    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    void preSourceTextHistoryReplaysWithoutSourceText(boolean preparedVersion) throws Exception {
        testEnvironment.close();
        testEnvironment = TestWorkflowEnvironment.newInstance();
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE)
                .registerWorkflowImplementationTypes(preparedVersion ? LegacyPreparedWorkflow.class : LegacyWorkflow.class);
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                .registerActivitiesImplementations(new StubPersistenceActivities());
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                .registerActivitiesImplementations(new StubAiActivities(), new StubCleanupActivities());
        testEnvironment.start();
        var workflow = workflow("TIKTOK");
        assertThat(workflow.run(request("TIKTOK")).status()).isEqualTo(ReferenceAnalysisStatus.COMPLETED);
        var history = testEnvironment.getWorkflowClient().fetchHistory(
                WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId());
        WorkflowReplayer.replayWorkflowExecution(history, ReferenceAnalysisPipelineWorkflowImpl.class);
        assertThat(StubAiActivities.LAST_METADATA_REQUEST.get()).doesNotContainKeys("includePreparedSource", "includeSourceText");
        assertThat(StubAiActivities.LAST_CLEANUP_REQUEST.get()).isNull();
    }

    @Test
    void oldFailureHistoryReplaysWithInternalInsteadOfNewTypedCode() throws Exception {
        testEnvironment.close();
        testEnvironment = TestWorkflowEnvironment.newInstance();
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE)
                .registerWorkflowImplementationTypes(LegacyFailureWorkflow.class);
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                .registerActivitiesImplementations(new StubPersistenceActivities());
        testEnvironment.newWorker(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                .registerActivitiesImplementations(new StubAiActivities());
        testEnvironment.start();
        StubAiActivities.failureCode = "MODEL_OUTPUT_INVALID";
        StubAiActivities.failureAtMetadata = true;
        var workflow = workflow("YOUTUBE");
        assertThat(workflow.run(request("YOUTUBE")).failure())
                .isEqualTo(com.java.bukae.project.entity.ReferenceFailure.INTERNAL);
        WorkflowReplayer.replayWorkflowExecution(testEnvironment.getWorkflowClient().fetchHistory(
                WorkflowStub.fromTyped(workflow).getExecution().getWorkflowId()), ReferenceAnalysisPipelineWorkflowImpl.class);
    }

    public static class LegacyFailureWorkflow implements ReferenceAnalysisPipelineWorkflow {
        @Override
        public ReferenceAnalysisPipelineResult run(ReferenceAnalysisPipelineRequest request) {
            var persistence = io.temporal.workflow.Workflow.newActivityStub(ReferenceAnalysisTemporalActivities.class,
                    io.temporal.activity.ActivityOptions.newBuilder()
                            .setTaskQueue(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                            .setStartToCloseTimeout(java.time.Duration.ofSeconds(120)).build());
            var ai = io.temporal.workflow.Workflow.newActivityStub(
                    ReferenceAnalysisPipelineWorkflowImpl.ReferenceAnalysisAiActivities.class,
                    io.temporal.activity.ActivityOptions.newBuilder()
                            .setTaskQueue(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                            .setStartToCloseTimeout(java.time.Duration.ofSeconds(1800))
                            .setRetryOptions(io.temporal.common.RetryOptions.newBuilder().setMaximumAttempts(1).build()).build());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("referenceAnalysisId", request.referenceAnalysisId());
            payload.put("sourceId", request.sourceId());
            persistence.markReferenceAnalysisMetadataPending(payload);
            try { ai.fetchReferenceMetadata(payload); }
            catch (Exception ignored) {
                payload.put("failure", Map.of("code", "INTERNAL", "message", "reference analysis failed", "retryable", false));
                persistence.recordReferenceAnalysisFailure(payload);
            }
            return new ReferenceAnalysisPipelineResult(ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                    request.referenceAnalysisId(), request.sourceId(), ReferenceAnalysisStatus.FAILED, null,
                    com.java.bukae.project.entity.ReferenceFailure.INTERNAL);
        }
    }

    /** Generates the pre-change activity sequence, without a version marker. */
    public static class LegacyWorkflow implements ReferenceAnalysisPipelineWorkflow {
        protected boolean preparedVersion() { return false; }

        @Override
        public ReferenceAnalysisPipelineResult run(ReferenceAnalysisPipelineRequest request) {
            if (preparedVersion()) {
                io.temporal.workflow.Workflow.getVersion("reference-prepared-source-v1",
                        io.temporal.workflow.Workflow.DEFAULT_VERSION, 1);
            }
            var persistence = io.temporal.workflow.Workflow.newActivityStub(ReferenceAnalysisTemporalActivities.class,
                    io.temporal.activity.ActivityOptions.newBuilder()
                            .setTaskQueue(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                            .setStartToCloseTimeout(java.time.Duration.ofSeconds(15))
                            .setScheduleToCloseTimeout(java.time.Duration.ofMinutes(5))
                            .setRetryOptions(io.temporal.common.RetryOptions.newBuilder()
                                    .setInitialInterval(java.time.Duration.ofSeconds(1)).setBackoffCoefficient(2.0)
                                    .setMaximumInterval(java.time.Duration.ofSeconds(10)).setMaximumAttempts(5).build()).build());
            var ai = io.temporal.workflow.Workflow.newActivityStub(
                    ReferenceAnalysisPipelineWorkflowImpl.ReferenceAnalysisAiActivities.class,
                    io.temporal.activity.ActivityOptions.newBuilder()
                            .setTaskQueue(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                            .setStartToCloseTimeout(java.time.Duration.ofSeconds(1800))
                            .setScheduleToCloseTimeout(java.time.Duration.ofSeconds(1860))
                            .setRetryOptions(io.temporal.common.RetryOptions.newBuilder().setMaximumAttempts(1).build()).build());
            Map<String, Object> payload = new LinkedHashMap<>();
            payload.put("referenceAnalysisId", request.referenceAnalysisId());
            payload.put("sourceId", request.sourceId());
            payload.put("workflowId", request.workflowId());
            payload.put("runId", io.temporal.workflow.Workflow.getInfo().getRunId());
            persistence.markReferenceAnalysisMetadataPending(payload);
            var metadata = ai.fetchReferenceMetadata(payload);
            payload.put("metadata", metadata);
            persistence.authorizeReferenceAnalysis(payload);
            var result = ai.analyzeIndividualReference(payload);
            payload.put("result", result);
            payload.put("persistenceAckId", UUID.randomUUID());
            var ack = persistence.persistReferenceAnalysisResult(payload);
            return new ReferenceAnalysisPipelineResult(ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                    request.referenceAnalysisId(), request.sourceId(), ReferenceAnalysisStatus.COMPLETED,
                    ack.persistenceAckId(), null);
        }
    }

    public static class LegacyPreparedWorkflow extends LegacyWorkflow {
        @Override
        protected boolean preparedVersion() { return true; }
    }

    private ReferenceAnalysisPipelineWorkflow workflow(String platform) {
        return testEnvironment.getWorkflowClient().newWorkflowStub(ReferenceAnalysisPipelineWorkflow.class,
                WorkflowOptions.newBuilder().setTaskQueue(ReferenceIntelligenceTemporalContract.WORKFLOW_TASK_QUEUE)
                        .setWorkflowId("prepared-" + platform + "-" + UUID.randomUUID()).build());
    }

    private ReferenceAnalysisPipelineRequest request(String platform) {
        Map<String, Object> source = source();
        source.put("platform", platform);
        source.put("originalUrl", "https://example.com/" + platform);
        return new ReferenceAnalysisPipelineRequest(ReferenceIntelligenceTemporalContract.WORKFLOW_INPUT_VERSION,
                ReferenceAnalysis.CONTRACT_VERSION_V3, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                source, "prepared-fixture-hash", "prepared-fixture");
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
        private static final AtomicReference<Map<String, Object>> LAST_METADATA_REQUEST = new AtomicReference<>();
        private static final AtomicReference<Map<String, Object>> LAST_CLEANUP_REQUEST = new AtomicReference<>();
        private static boolean prepared, failAnalysis, failCleanup, blockAnalysis;
        private static String sourceText;
        private static String failureCode;
        private static boolean failureAtMetadata, malformedDetails, legacyDurationDetails;
        private static volatile boolean analysisDrained;
        private static CountDownLatch analysisStarted;

        private ApplicationFailure typedFailure(Map<String, Object> request) {
            Map<String, Object> details = new LinkedHashMap<>(Map.of(
                    "schemaVersion", "reference-analysis-error.v1", "code", failureCode, "retryable", false,
                    "referenceAnalysisId", request.get("referenceAnalysisId"), "sourceId", request.get("sourceId"),
                    "applicationAttempt", 2, "stage", "MATERIALIZATION"));
            if (legacyDurationDetails) {
                details.remove("stage");
                details.put("durationSec", "SOURCE_UNAVAILABLE".equals(failureCode) ? 120 : null);
                details.put("maxDurationSec", "SOURCE_UNAVAILABLE".equals(failureCode) ? null : 180);
            }
            if (malformedDetails) details.put("message", "vendor secret");
            return ApplicationFailure.newNonRetryableFailure("vendor secret description", "REFERENCE_ANALYSIS_FAILURE", details);
        }

        @Override
        public Map<String, Object> fetchReferenceMetadata(Map<String, Object> request) {
            LAST_METADATA_REQUEST.set(new LinkedHashMap<>(request));
            if (failureCode != null && failureAtMetadata) throw typedFailure(request);
            if (!prepared) return sourceText == null ? Map.of("durationSec", 120.0d)
                    : Map.of("durationSec", 120.0d, "sourceText", sourceText);
            Map<String, Object> artifact = new LinkedHashMap<>();
            artifact.put("schemaVersion", ReferenceIntelligenceTemporalContract.PREPARED_SOURCE_VERSION);
            for (String field : List.of("referenceAnalysisId", "sourceId", "originalUrl", "platform")) {
                artifact.put(field, request.get(field));
            }
            artifact.put("mode", "apify_external_uri");
            artifact.put("fileUri", "https://api.apify.com/v2/key-value-stores/store/records/video");
            artifact.put("mimeType", "video/mp4");
            artifact.put("durationSec", 120.0d);
            artifact.put("selectedField", "videoUrl");
            artifact.put("kvsStoreId", "store");
            artifact.put("kvsRecordKey", "video");
            return Map.of("durationSec", 120.0d, "preparedSource", artifact);
        }

        @Override
        public Map<String, Object> analyzeIndividualReference(Map<String, Object> request) {
            LAST_ANALYSIS_REQUEST.set(new LinkedHashMap<>(request));
            if (failureCode != null && !failureAtMetadata) throw typedFailure(request);
            if (failAnalysis) throw ApplicationFailure.newNonRetryableFailure("fixture failure", "INTERNAL");
            if (blockAnalysis) {
                analysisStarted.countDown();
                try {
                    while (true) {
                        Thread.sleep(20);
                        Activity.getExecutionContext().heartbeat("waiting");
                    }
                } catch (InterruptedException interrupted) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(interrupted);
                } finally {
                    analysisDrained = true;
                }
            }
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

    private static final class StubCleanupActivities implements ReferenceAnalysisPipelineWorkflowImpl.ReferencePreparedSourceCleanupActivities {
        @Override
        public Map<String, Object> cleanupReferencePreparedSource(Map<String, Object> request) {
            if (StubAiActivities.blockAnalysis && !StubAiActivities.analysisDrained) {
                throw new AssertionError("cleanup must wait for analysis cancellation completion");
            }
            StubAiActivities.LAST_CLEANUP_REQUEST.set(new LinkedHashMap<>(request));
            if (StubAiActivities.failCleanup) throw ApplicationFailure.newNonRetryableFailure("cleanup fixture", "INTERNAL");
            return Map.of("cleanupAttempted", true);
        }
    }

    private static final class StubPersistenceActivities implements ReferenceAnalysisTemporalActivities {

        private static final AtomicReference<Map<String, Object>> LAST_AUTHORIZATION = new AtomicReference<>();
        private static boolean rejectAuthorization;
        private static final AtomicReference<Map<String, Object>> LAST_FAILURE = new AtomicReference<>();

        @Override
        public void markReferenceAnalysisMetadataPending(Map<String, Object> request) {
        }

        @Override
        public ReferenceAnalysisAuthorizationAck authorizeReferenceAnalysis(Map<String, Object> request) {
            LAST_AUTHORIZATION.set(new LinkedHashMap<>(request));
            return new ReferenceAnalysisAuthorizationAck(
                    ReferenceIntelligenceTemporalContract.AUTHORIZATION_ACK_VERSION,
                    UUID.fromString(request.get("referenceAnalysisId").toString()),
                    UUID.fromString(request.get("sourceId").toString()),
                    rejectAuthorization ? "REJECTED" : "AUTHORIZED", "ADMITTED", null, null);
        }

        @Override
        public ReferenceAnalysisPersistenceAck persistReferenceAnalysisResult(Map<String, Object> request) {
            return new ReferenceAnalysisPersistenceAck(
                    ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_ACK_VERSION,
                    ReferenceAnalysis.CONTRACT_VERSION_V3,
                    UUID.fromString(request.get("referenceAnalysisId").toString()),
                    UUID.fromString(request.get("sourceId").toString()),
                    "APPLIED", "COMPLETED", "COMPLETED",
                    UUID.fromString(request.get("persistenceAckId").toString()), null, null);
        }

        @Override
        public ReferenceAnalysisFailureAck recordReferenceAnalysisFailure(Map<String, Object> request) {
            LAST_FAILURE.set(new LinkedHashMap<>(request));
            return new ReferenceAnalysisFailureAck(ReferenceIntelligenceTemporalContract.FAILURE_ACK_VERSION,
                    UUID.fromString(request.get("referenceAnalysisId").toString()),
                    UUID.fromString(request.get("sourceId").toString()), "APPLIED", "FAILED", "FAILED", null, null);
        }
    }
}
