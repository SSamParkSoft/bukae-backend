package com.java.bukae.project.workflow.reference;

import com.java.bukae.project.entity.ReferenceAnalysisStatus;
import com.java.bukae.project.entity.ReferenceFailure;
import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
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
                    .setStartToCloseTimeout(Duration.ofSeconds(15))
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
                    .setStartToCloseTimeout(Duration.ofSeconds(600))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(30))
                    .setRetryOptions(RetryOptions.newBuilder()
                            .setInitialInterval(Duration.ofSeconds(2))
                            .setBackoffCoefficient(2.0)
                            .setMaximumInterval(Duration.ofSeconds(30))
                            .setMaximumAttempts(3)
                            .build())
                    .build());

    @Override
    public ReferenceAnalysisPipelineResult run(ReferenceAnalysisPipelineRequest request) {
        try {
            persistenceActivities.markReferenceAnalysisMetadataPending(baseRequest(request, "METADATA_PENDING"));

            Map<String, Object> metadataRequest = new LinkedHashMap<>();
            metadataRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.METADATA_PAYLOAD_VERSION);
            metadataRequest.put("referenceAnalysisId", request.referenceAnalysisId());
            metadataRequest.put("sourceId", request.sourceId());
            metadataRequest.put("originalUrl", request.source().get("originalUrl"));
            metadataRequest.put("platform", request.source().get("platform"));
            metadataRequest.put("platformVideoId", request.source().get("platformVideoId"));
            metadataRequest.put("durationSec", null);
            Map<String, Object> metadata = aiActivities.fetchReferenceMetadata(metadataRequest);

            Map<String, Object> authorization = baseRequest(request, "AUTHORIZATION");
            authorization.put("schemaVersion", ReferenceIntelligenceTemporalContract.AUTHORIZATION_PAYLOAD_VERSION);
            authorization.put("metadata", metadata);
            authorization.put("timecodes", List.of());
            ReferenceAnalysisAuthorizationAck authorizationAck =
                    persistenceActivities.authorizeReferenceAnalysis(authorization);
            if (!"AUTHORIZED".equals(authorizationAck.status())) {
                return failureResult(request, ReferenceFailure.INTERNAL, "authorization did not reserve credit");
            }

            Map<String, Object> analysisRequest = new LinkedHashMap<>();
            analysisRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.INDIVIDUAL_ANALYSIS_PAYLOAD_VERSION);
            analysisRequest.put("referenceAnalysisId", request.referenceAnalysisId());
            analysisRequest.put("sourceId", request.sourceId());
            Map<String, Object> source = new LinkedHashMap<>();
            source.put("originalUrl", request.source().get("originalUrl"));
            source.put("platform", request.source().get("platform"));
            source.put("platformVideoId", request.source().get("platformVideoId"));
            source.put("durationSec", metadata.get("durationSec"));
            analysisRequest.put("source", source);
            analysisRequest.put("generatedAt", Instant.ofEpochMilli(Workflow.currentTimeMillis()).toString());
            analysisRequest.put("analysisContext", analysisContext(request));
            Map<String, Object> result = aiActivities.analyzeIndividualReference(analysisRequest);

            UUID persistenceAckId = java.util.UUID.randomUUID();
            Map<String, Object> persistenceRequest = baseRequest(request, "PERSISTENCE");
            persistenceRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION);
            persistenceRequest.put("result", result);
            persistenceRequest.put("durationSec", metadata.get("durationSec"));
            persistenceRequest.put("timecodes", List.of());
            persistenceRequest.put("persistenceAckId", persistenceAckId);
            ReferenceAnalysisPersistenceAck persistenceAck =
                    persistenceActivities.persistReferenceAnalysisResult(persistenceRequest);
            if (!"COMPLETED".equals(persistenceAck.resultStatus())) {
                return failureResult(request, ReferenceFailure.PERSISTENCE_FAILED, "result persistence did not complete");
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
            ReferenceFailure referenceFailure = classify(failure);
            return failureResult(request, referenceFailure, failureMessage(failure));
        }
    }

    private ReferenceAnalysisPipelineResult failureResult(
            ReferenceAnalysisPipelineRequest request,
            ReferenceFailure failure,
            String message
    ) {
        Map<String, Object> failureRequest = baseRequest(request, stageFor(failure));
        failureRequest.put("schemaVersion", ReferenceIntelligenceTemporalContract.FAILURE_PAYLOAD_VERSION);
        failureRequest.put("failure", failure.name());
        failureRequest.put("retryable", failure == ReferenceFailure.SOURCE_UNAVAILABLE);
        failureRequest.put("error", message);
        ReferenceAnalysisFailureAck ack = persistenceActivities.recordReferenceAnalysisFailure(failureRequest);
        ReferenceAnalysisStatus status = "EXPIRED".equals(ack.resultStatus())
                ? ReferenceAnalysisStatus.EXPIRED : ReferenceAnalysisStatus.FAILED;
        return new ReferenceAnalysisPipelineResult(
                ReferenceIntelligenceTemporalContract.WORKFLOW_RESULT_VERSION,
                request.referenceAnalysisId(),
                request.sourceId(),
                status,
                null,
                failure
        );
    }

    private Map<String, Object> baseRequest(ReferenceAnalysisPipelineRequest request, String stage) {
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("referenceAnalysisId", request.referenceAnalysisId());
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

    private ReferenceFailure classify(Throwable failure) {
        String text = failureMessage(failure);
        if (text.contains("DURATION_EXCEEDED")) {
            return ReferenceFailure.DURATION_EXCEEDED;
        }
        if (text.contains("METADATA_UNAVAILABLE")) {
            return ReferenceFailure.METADATA_UNAVAILABLE;
        }
        if (text.contains("SOURCE_UNAVAILABLE")) {
            return ReferenceFailure.SOURCE_UNAVAILABLE;
        }
        if (failure instanceof io.temporal.failure.CanceledFailure) {
            return ReferenceFailure.EXPIRED;
        }
        return ReferenceFailure.INTERNAL;
    }

    private String stageFor(ReferenceFailure failure) {
        return switch (failure) {
            case METADATA_UNAVAILABLE, DURATION_EXCEEDED -> "METADATA";
            case SOURCE_UNAVAILABLE, ANALYSIS_FAILED, INTERNAL -> "ANALYSIS";
            case PERSISTENCE_FAILED -> "PERSISTENCE";
            case EXPIRED -> "TIMEOUT";
            default -> "ANALYSIS";
        };
    }

    private String failureMessage(Throwable failure) {
        Throwable current = failure;
        StringBuilder message = new StringBuilder();
        while (current != null) {
            if (!message.isEmpty()) {
                message.append(" | ");
            }
            if (current instanceof ActivityFailure activityFailure && activityFailure.getCause() != null) {
                message.append(activityFailure.getCause().getMessage());
            } else if (current.getMessage() != null) {
                message.append(current.getMessage());
            }
            current = current.getCause();
        }
        return message.length() > 2000 ? message.substring(0, 2000) : message.toString();
    }

    @ActivityInterface
    public interface ReferenceAnalysisAiActivities {
        @ActivityMethod(name = ReferenceIntelligenceTemporalContract.FETCH_REFERENCE_METADATA)
        Map<String, Object> fetchReferenceMetadata(Map<String, Object> request);

        @ActivityMethod(name = ReferenceIntelligenceTemporalContract.ANALYZE_INDIVIDUAL_REFERENCE)
        Map<String, Object> analyzeIndividualReference(Map<String, Object> request);
    }
}
