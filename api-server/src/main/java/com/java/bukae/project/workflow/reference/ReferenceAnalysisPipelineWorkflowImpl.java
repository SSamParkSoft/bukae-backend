package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import io.temporal.activity.ActivityCancellationType;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.ApplicationFailure;
import io.temporal.workflow.Workflow;
import lombok.extern.slf4j.Slf4j;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Slf4j
public class ReferenceAnalysisPipelineWorkflowImpl implements ReferenceAnalysisPipelineWorkflow {

    private final ReferenceAnalysisTemporalActivities persistenceActivities = Workflow.newActivityStub(
            ReferenceAnalysisTemporalActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(ReferenceIntelligenceTemporalContract.BACKEND_PERSISTENCE_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(120))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(5))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2.0)
                            .setMaximumInterval(Duration.ofSeconds(10))
                            .setMaximumAttempts(5)
                            .build())
                    .build());

    private final ReferenceAnalysisAiActivities aiActivities = Workflow.newActivityStub(
            ReferenceAnalysisAiActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(1800))
                    .setScheduleToCloseTimeout(Duration.ofSeconds(1860))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setMaximumAttempts(1)
                            .build())
                    .build());

    private final ReferenceAnalysisAiActivities preparedSourceAiActivities = Workflow.newActivityStub(
            ReferenceAnalysisAiActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(1800))
                    .setScheduleToCloseTimeout(Duration.ofSeconds(1860))
                    .setHeartbeatTimeout(Duration.ofSeconds(30))
                    .setCancellationType(ActivityCancellationType.WAIT_CANCELLATION_COMPLETED)
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build())
                    .build());

    private final ReferencePreparedSourceCleanupActivities cleanupActivities = Workflow.newActivityStub(
            ReferencePreparedSourceCleanupActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(ReferenceIntelligenceTemporalContract.AI_ANALYSIS_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(30))
                    .setScheduleToCloseTimeout(Duration.ofSeconds(60))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build())
                    .build());

    @Override
    public ReferenceAnalysisPipelineResult run(ReferenceAnalysisPipelineRequest request) {
        int preparedSourceVersion = Workflow.getVersion(
                "reference-prepared-source-v1", Workflow.DEFAULT_VERSION, 1);
        int sourceTextVersion = Workflow.getVersion(
                "reference-source-text-v1", Workflow.DEFAULT_VERSION, 1);
        // Keep failure activity payloads unchanged when replaying histories created before typed failures.
        int failureContractVersion = Workflow.getVersion(
                "reference-terminal-failure-v1", Workflow.DEFAULT_VERSION, 1);
        Map<String, Object> preparedSource = null;
        try {
            Map<String, Object> metadataPending = baseRequest(request, "METADATA_PENDING");
            metadataPending.put("schemaVersion", ReferenceIntelligenceTemporalContract.METADATA_PAYLOAD_VERSION);
            persistenceActivities.markReferenceAnalysisMetadataPending(metadataPending);

            Map<String, Object> metadataRequest = new LinkedHashMap<>();
            metadataRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.METADATA_PAYLOAD_VERSION);
            metadataRequest.put("referenceAnalysisId", request.referenceAnalysisId());
            metadataRequest.put("sourceId", request.sourceId());
            metadataRequest.put("originalUrl", request.source().get("originalUrl"));
            metadataRequest.put("platform", request.source().get("platform"));
            metadataRequest.put("platformVideoId", request.source().get("platformVideoId"));
            metadataRequest.put("durationSec", null);
            if (preparedSourceVersion == 1) {
                metadataRequest.put("includePreparedSource", true);
            }
            if (sourceTextVersion == 1) {
                metadataRequest.put("includeSourceText", true);
            }
            ReferenceAnalysisAiActivities selectedAiActivities = preparedSourceVersion == 1
                    ? preparedSourceAiActivities : aiActivities;
            Map<String, Object> metadata = selectedAiActivities.fetchReferenceMetadata(metadataRequest);
            if (preparedSourceVersion == 1 && metadata.get("preparedSource") instanceof Map<?, ?> artifact) {
                @SuppressWarnings("unchecked")
                Map<String, Object> typedArtifact = (Map<String, Object>) artifact;
                preparedSource = new LinkedHashMap<>(typedArtifact);
            }
            Map<String, Object> authorizationMetadata = metadata;
            if (preparedSourceVersion == 1 && metadata.containsKey("preparedSource")) {
                authorizationMetadata = new LinkedHashMap<>(metadata);
                authorizationMetadata.remove("preparedSource");
            }

            Map<String, Object> authorization = baseRequest(request, "AUTHORIZATION");
            authorization.put("schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION);
            authorization.put("metadata", authorizationMetadata);
            authorization.put("timecodes", List.of());
            ReferenceAnalysisAuthorizationAck authorizationAck =
                    persistenceActivities.authorizeReferenceAnalysis(authorization);
            if (!"AUTHORIZED".equals(authorizationAck.status())) {
                return failureResult(request, FailureDescriptor.internal("authorization was not admitted"));
            }

            Map<String, Object> analysisRequest = new LinkedHashMap<>();
            analysisRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.INDIVIDUAL_ANALYSIS_PAYLOAD_VERSION);
            analysisRequest.put("contractVersion", request.contractVersion());
            analysisRequest.put("referenceAnalysisId", request.referenceAnalysisId());
            analysisRequest.put("sourceId", request.sourceId());
            analysisRequest.put("workflowId", request.workflowId());
            analysisRequest.put("runId", Workflow.getInfo().getRunId());
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("originalUrl", request.source().get("originalUrl"));
            source.put("platform", request.source().get("platform"));
            source.put("platformVideoId", request.source().get("platformVideoId"));
            source.put("durationSec", metadata.get("durationSec"));
            if (sourceTextVersion == 1 && metadata.containsKey("sourceText")) {
                source.put("sourceText", metadata.get("sourceText"));
            }
            analysisRequest.put("source", source);
            analysisRequest.put("generatedAt", Instant.ofEpochMilli(Workflow.currentTimeMillis()).toString());
            analysisRequest.put("analysisContext", analysisContext(request));
            if (preparedSource != null) {
                analysisRequest.put("preparedSource", preparedSource);
            }
            Map<String, Object> result = (preparedSource != null ? preparedSourceAiActivities : aiActivities)
                    .analyzeIndividualReference(analysisRequest);

            UUID persistenceAckId = UUID.randomUUID();
            Map<String, Object> persistenceRequest = baseRequest(request, "PERSISTENCE");
            persistenceRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION);
            persistenceRequest.put("contractVersion", request.contractVersion());
            persistenceRequest.put("result", result);
            persistenceRequest.put("durationSec", metadata.get("durationSec"));
            persistenceRequest.put("timecodes", List.of());
            persistenceRequest.put("persistenceAckId", persistenceAckId);
            ReferenceAnalysisPersistenceAck persistenceAck =
                    persistenceActivities.persistReferenceAnalysisResult(persistenceRequest);
            if (!"COMPLETED".equals(persistenceAck.resultStatus())) {
                return failureResult(request, FailureDescriptor.internal("result persistence did not complete"));
            }
            return new ReferenceAnalysisPipelineResult(
                    ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                    request.referenceAnalysisId(),
                    request.sourceId(),
                    ReferenceAnalysisStatus.COMPLETED,
                    persistenceAck.persistenceAckId(),
                    null
            );
        } catch (Throwable failure) {
            return failureResult(request, classify(request, failure, failureContractVersion));
        } finally {
            if (preparedSourceVersion == 1 && preparedSource != null) {
                Map<String, Object> cleanupRequest = new LinkedHashMap<>();
                cleanupRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.PREPARED_SOURCE_VERSION);
                cleanupRequest.put("referenceAnalysisId", request.referenceAnalysisId());
                cleanupRequest.put("sourceId", request.sourceId());
                cleanupRequest.put("originalUrl", request.source().get("originalUrl"));
                cleanupRequest.put("platform", request.source().get("platform"));
                cleanupRequest.put("preparedSource", preparedSource);
                Workflow.newDetachedCancellationScope(() -> {
                    try {
                        cleanupActivities.cleanupReferencePreparedSource(cleanupRequest);
                    } catch (Exception cleanupFailure) {
                        log.warn("Prepared reference source cleanup failed for {}", request.referenceAnalysisId());
                    }
                }).run();
            }
        }
    }

    private ReferenceAnalysisPipelineResult failureResult(
            ReferenceAnalysisPipelineRequest request,
            FailureDescriptor failure
    ) {
        Map<String, Object> failureRequest = baseRequest(request, failure.stage());
        failureRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION);
        failureRequest.put("failure", Map.of(
                "code", failure.code(),
                "message", failure.message(),
                "retryable", failure.retryable()));
        ReferenceAnalysisFailureAck ack = persistenceActivities.recordReferenceAnalysisFailure(failureRequest);
        ReferenceAnalysisStatus status = "EXPIRED".equals(ack.resultStatus())
                ? ReferenceAnalysisStatus.EXPIRED : ReferenceAnalysisStatus.FAILED;
        return new ReferenceAnalysisPipelineResult(
                ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                request.referenceAnalysisId(),
                request.sourceId(),
                status,
                null,
                toReferenceFailure(failure.code())
        );
    }

    private Map<String, Object> baseRequest(ReferenceAnalysisPipelineRequest request, String stage) {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("referenceAnalysisId", request.referenceAnalysisId());
        base.put("contractVersion", request.contractVersion());
        base.put("sourceId", request.sourceId());
        base.put("userId", request.userId());
        base.put("workflowId", request.workflowId());
        base.put("runId", Workflow.getInfo().getRunId());
        base.put("attempt", 1);
        base.put("idempotencyKey", request.requestHash());
        base.put("stage", stage);
        return base;
    }

    private Map<String, Object> analysisContext(ReferenceAnalysisPipelineRequest request) {
        Map<String, Object> context = new LinkedHashMap<>();
        context.put("sourceUrl", request.source().get("originalUrl"));
        context.put("userId", request.userId());
        String namespace = "reference-" + request.referenceAnalysisId();
        context.put("projectId", namespace);
        context.put("benchmarkSubmissionId", namespace);
        context.put("referenceMode", "REFERENCE_V1");
        return context;
    }

    private FailureDescriptor classify(ReferenceAnalysisPipelineRequest request, Throwable failure, int failureContractVersion) {
        ApplicationFailure applicationFailure = applicationFailure(failure);
        if (applicationFailure != null
                && ReferenceIntelligenceTemporalContract.ACTIVITY_FAILURE_TYPE.equals(applicationFailure.getType())) {
            try {
                @SuppressWarnings("unchecked")
                Map<String, Object> details = applicationFailure.getDetails().get(0, Map.class);
                boolean legacyDurationEnvelope = failureContractVersion == 1 && details != null
                        && details.keySet().equals(java.util.Set.of("schemaVersion", "code", "retryable",
                        "referenceAnalysisId", "sourceId", "durationSec", "maxDurationSec", "applicationAttempt"))
                        && java.util.Set.of("SOURCE_UNAVAILABLE", "INVALID_INPUT", "UNSUPPORTED_PLATFORM", "METADATA_UNAVAILABLE",
                        "DURATION_EXCEEDED", "DURATION_CONTRACT_INVALID", "REFERENCE_DURATION_CONTRACT_INVALID")
                        .contains(String.valueOf(details.get("code")));
                if (details != null
                        && (legacyDurationEnvelope || details.keySet().equals(java.util.Set.of(
                        "schemaVersion", "code", "retryable", "referenceAnalysisId", "sourceId",
                        "applicationAttempt", "stage")))
                        && ReferenceIntelligenceTemporalContract.ACTIVITY_ERROR_VERSION.equals(details.get("schemaVersion"))
                        && details.get("retryable") instanceof Boolean
                        && request.referenceAnalysisId().toString().equals(String.valueOf(details.get("referenceAnalysisId")))
                        && request.sourceId().toString().equals(String.valueOf(details.get("sourceId")))) {
                    String code = code(details.get("code"), failureContractVersion);
                    String stage = legacyDurationEnvelope ? "MATERIALIZATION" : stage(details.get("stage"));
                    int applicationAttempt = applicationAttempt(details.get("applicationAttempt"));
                    if (failureContractVersion == 1 && details.get("applicationAttempt") instanceof Number number
                            && number.doubleValue() != applicationAttempt) applicationAttempt = -1;
                    boolean sourceRestriction = "SOURCE_AGE_RESTRICTED".equals(code)
                            || "SOURCE_ACCESS_RESTRICTED".equals(code);
                    if (code != null && stage != null && applicationAttempt > 0
                            && (!sourceRestriction || (Boolean.FALSE.equals(details.get("retryable"))
                            && "MATERIALIZATION".equals(stage)))) {
                        return FailureDescriptor.terminal(code, stage, applicationAttempt);
                    }
                }
            } catch (RuntimeException ignored) {
                // Malformed/unknown ApplicationError is deliberately INTERNAL.
            }
        }
        return FailureDescriptor.internal("reference analysis failed");
    }

    private ApplicationFailure applicationFailure(Throwable failure) {
        Throwable current = failure;
        while (current != null) {
            if (current instanceof ApplicationFailure applicationFailure) {
                return applicationFailure;
            }
            current = current instanceof ActivityFailure activityFailure && activityFailure.getCause() != null
                    ? activityFailure.getCause() : current.getCause();
        }
        return null;
    }

    private String code(Object value, int failureContractVersion) {
        return switch (String.valueOf(value)) {
            case "PROVIDER_RATE_LIMITED", "SOURCE_UNAVAILABLE", "INTERNAL" -> String.valueOf(value);
            case "KOREAN_NARRATIVE_REQUIRED", "MODEL_OUTPUT_INVALID", "PROVIDER_TEMPORARY_ERROR",
                    "INVALID_INPUT", "UNSUPPORTED_PLATFORM", "METADATA_UNAVAILABLE", "DURATION_EXCEEDED",
                    "DURATION_CONTRACT_INVALID" -> failureContractVersion == 1 ? String.valueOf(value) : null;
            case "REFERENCE_DURATION_CONTRACT_INVALID" -> failureContractVersion == 1 ? "DURATION_CONTRACT_INVALID" : null;
            case "SOURCE_AGE_RESTRICTED", "SOURCE_ACCESS_RESTRICTED" ->
                    Workflow.getVersion("reference-source-restrictions-v1", Workflow.DEFAULT_VERSION, 1)
                            == Workflow.DEFAULT_VERSION ? null : String.valueOf(value);
            default -> null;
        };
    }

    private String stage(Object value) {
        return switch (String.valueOf(value)) {
            case "GEMINI", "MATERIALIZATION", "VALIDATION", "INTERNAL" -> String.valueOf(value);
            default -> null;
        };
    }

    private int applicationAttempt(Object value) {
        if (!(value instanceof Number number)) {
            return -1;
        }
        int attempt = number.intValue();
        return attempt == 1 || attempt == 2 ? attempt : -1;
    }

    private ReferenceFailure toReferenceFailure(String code) {
        try {
            return ReferenceFailure.valueOf(code);
        } catch (IllegalArgumentException ignored) {
            return ReferenceFailure.INTERNAL;
        }
    }

    @ActivityInterface
    public interface ReferenceAnalysisAiActivities {
        @ActivityMethod(name = ReferenceIntelligenceTemporalContract.FETCH_REFERENCE_METADATA)
        Map<String, Object> fetchReferenceMetadata(Map<String, Object> request);

        @ActivityMethod(name = ReferenceIntelligenceTemporalContract.ANALYZE_INDIVIDUAL_REFERENCE)
        Map<String, Object> analyzeIndividualReference(Map<String, Object> request);
    }

    @ActivityInterface
    public interface ReferencePreparedSourceCleanupActivities {
        @ActivityMethod(name = ReferenceIntelligenceTemporalContract.CLEANUP_REFERENCE_PREPARED_SOURCE)
        Map<String, Object> cleanupReferencePreparedSource(Map<String, Object> request);
    }

    private record FailureDescriptor(
            String code,
            String stage,
            boolean retryable,
            String message,
            int applicationAttempt
    ) {
        private static FailureDescriptor terminal(String code, String stage, int applicationAttempt) {
            String message = switch (code) {
                case "PROVIDER_RATE_LIMITED" -> "AI provider rate limit이 발생했습니다.";
                case "SOURCE_UNAVAILABLE" -> "원본 영상을 준비할 수 없습니다.";
                case "SOURCE_AGE_RESTRICTED" -> "연령 제한이 있는 영상은 분석할 수 없습니다. 다른 영상 링크를 입력해 주세요.";
                case "SOURCE_ACCESS_RESTRICTED" -> "원본 플랫폼에서 접근이 제한된 영상입니다. 공개된 다른 영상 링크를 입력해 주세요.";
                default -> "Reference analysis를 처리하지 못했습니다.";
            };
            return new FailureDescriptor(code, stage, false, message, applicationAttempt);
        }

        private static FailureDescriptor internal(String message) {
            return new FailureDescriptor("INTERNAL", "INTERNAL", false, message, 1);
        }
    }
}
