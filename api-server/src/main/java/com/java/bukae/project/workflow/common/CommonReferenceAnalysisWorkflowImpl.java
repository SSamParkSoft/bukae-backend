package com.java.bukae.project.workflow.common;

import com.java.bukae.project.entity.CommonReferenceAnalysis;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.ActivityFailure;
import io.temporal.failure.CanceledFailure;
import io.temporal.workflow.Workflow;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class CommonReferenceAnalysisWorkflowImpl implements CommonReferenceAnalysisWorkflow {
    private final ReferenceIdeationTemporalActivities ideationPersistence = Workflow.newActivityStub(
            ReferenceIdeationTemporalActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(120))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(5))
                    .setRetryOptions(RetryOptions.newBuilder().setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2).setMaximumInterval(Duration.ofSeconds(10))
                            .setMaximumAttempts(5).build())
                    .build());
    private final CommonReferenceAnalysisTemporalActivities persistence = Workflow.newActivityStub(
            CommonReferenceAnalysisTemporalActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(120))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(5))
                    .setRetryOptions(RetryOptions.newBuilder().setInitialInterval(Duration.ofSeconds(1))
                            .setBackoffCoefficient(2).setMaximumInterval(Duration.ofSeconds(10))
                            .setMaximumAttempts(5).build())
                    .build());
    private final ReferenceIdeationAiActivities ideationAi = Workflow.newActivityStub(
            ReferenceIdeationAiActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(1800))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(31))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(1).build())
                    .build());

    @Override
    public Map<String, Object> run(Map<String, Object> request) {
        UUID commonId = uuid(request.get("commonAnalysisId"));
        boolean ideation = CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(String.valueOf(request.get("contractVersion")));
        if (!ideation) {
            throw new IllegalArgumentException("legacy common reference workflow is retired");
        }
        if (!commonId.equals(uuid(request.get("referenceIdeationId")))) {
            throw new IllegalArgumentException("reference ideation identity does not match common analysis identity");
        }
        try {
            persistence.markCommonReferenceAnalyzing(request);
            return runIdeation(request, commonId);
        } catch (Throwable error) {
            Map<String, Object> failure = new LinkedHashMap<>(request);
            failure.put("runId", Workflow.getInfo().getRunId());
            boolean canceled = error instanceof CanceledFailure
                    || error instanceof ActivityFailure && error.getCause() instanceof CanceledFailure;
            failure.put("failure", canceled ? "EXPIRED" : "INTERNAL");
            CommonReferenceAnalysisFailureAck[] detachedAck = new CommonReferenceAnalysisFailureAck[1];
            Workflow.newDetachedCancellationScope(() -> detachedAck[0] =
                    ideationPersistence.recordReferenceIdeationFailure(ideationFailureRequest(failure))).run();
            CommonReferenceAnalysisFailureAck ack = detachedAck[0];
            return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION,
                    "commonAnalysisId", commonId, "resultStatus", ack.resultStatus());
        }
    }

    private Map<String, Object> ideationFailureRequest(Map<String, Object> failure) {
        Map<String, Object> request = new LinkedHashMap<>(failure);
        request.put("schemaVersion", CommonReferenceAnalysisTemporalContract.FAILURE_ACK_VERSION);
        request.put("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        request.put("workflowId", Workflow.getInfo().getWorkflowId());
        request.put("runId", Workflow.getInfo().getRunId());
        return request;
    }

    private Map<String, Object> runIdeation(Map<String, Object> request, UUID commonId) {
        Map<String, Object> aiRequest = new LinkedHashMap<>();
        aiRequest.put("schemaVersion", CommonReferenceAnalysisTemporalContract.IDEATION_INPUT_VERSION);
        aiRequest.put("contractVersion", CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1);
        aiRequest.put("referenceIdeationId", request.get("referenceIdeationId"));
        aiRequest.put("sourceIds", request.get("sourceIds"));
        aiRequest.put("sources", request.get("sources"));
        aiRequest.put("workflowId", Workflow.getInfo().getWorkflowId());
        aiRequest.put("runId", Workflow.getInfo().getRunId());
        Map<String, Object> envelope = ideationAi.analyzeReferenceIdeation(aiRequest);
        Map<String, Object> result = unwrapIdeationEnvelope(envelope, aiRequest);
        Map<String, Object> persist = new LinkedHashMap<>(request);
        persist.put("schemaVersion", CommonReferenceAnalysisTemporalContract.PERSISTENCE_VERSION);
        persist.put("result", result);
        persist.put("workflowId", Workflow.getInfo().getWorkflowId());
        persist.put("runId", Workflow.getInfo().getRunId());
        CommonReferenceAnalysisPersistenceAck ack = ideationPersistence.persistReferenceIdeationResult(persist);
        return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION,
                "commonAnalysisId", commonId, "resultStatus", ack.resultStatus());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrapIdeationEnvelope(Map<String, Object> envelope, Map<String, Object> request) {
        Set<String> keys = Set.of("schemaVersion", "contractVersion", "referenceIdeationId", "sourceIds", "workflowId", "runId", "applicationAttempt", "result");
        if (envelope == null || !keys.equals(envelope.keySet())
                || !CommonReferenceAnalysisTemporalContract.IDEATION_ACTIVITY_RESULT_VERSION.equals(envelope.get("schemaVersion"))
                || !CommonReferenceAnalysis.CONTRACT_VERSION_IDEATION_V1.equals(envelope.get("contractVersion"))
                || !String.valueOf(request.get("referenceIdeationId")).equals(String.valueOf(envelope.get("referenceIdeationId")))
                || !String.valueOf(request.get("sourceIds")).equals(String.valueOf(envelope.get("sourceIds")))
                || !String.valueOf(request.get("workflowId")).equals(String.valueOf(envelope.get("workflowId")))
                || !String.valueOf(request.get("runId")).equals(String.valueOf(envelope.get("runId")))
                || !positiveIntegral(envelope.get("applicationAttempt")) || !(envelope.get("result") instanceof Map<?, ?>)) {
            throw new IllegalArgumentException("invalid reference ideation activity envelope");
        }
        Map<String, Object> result = (Map<String, Object>) envelope.get("result");
        if (!CommonReferenceAnalysisTemporalContract.IDEATION_RESULT_VERSION.equals(result.get("schemaVersion"))) {
            throw new IllegalArgumentException("invalid reference ideation result");
        }
        return result;
    }

    private UUID uuid(Object value) {
        return value instanceof UUID id ? id : UUID.fromString(String.valueOf(value));
    }

    private boolean positiveIntegral(Object value) {
        if (!(value instanceof Number number)) return false;
        double decimal = number.doubleValue();
        return Double.isFinite(decimal) && decimal > 0 && decimal == Math.rint(decimal);
    }

}
