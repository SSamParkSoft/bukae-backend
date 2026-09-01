package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.CanceledFailure;
import io.temporal.workflow.Workflow;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public class CommonReferenceAnalysisWorkflowImpl implements CommonReferenceAnalysisWorkflow {
    private static final String ENVELOPE_UNWRAP_VERSION_CHANGE_ID = "common-ai-envelope-unwrap";
    private static final int ENVELOPE_UNWRAP_VERSION = 1;
    private static final Set<String> AI_ENVELOPE_KEYS = Set.of(
            "schemaVersion", "contractVersion", "commonAnalysisId", "sourceIds", "workflowId", "runId",
            "applicationAttempt", "result");
    private final CommonReferenceAnalysisTemporalActivities persistence = Workflow.newActivityStub(
            CommonReferenceAnalysisTemporalActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.PERSISTENCE_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(15))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(5))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(5).build())
                    .build());
    private final CommonReferenceAiActivities ai = Workflow.newActivityStub(
            CommonReferenceAiActivities.class,
            ActivityOptions.newBuilder()
                    .setTaskQueue(CommonReferenceAnalysisTemporalContract.AI_TASK_QUEUE)
                    .setStartToCloseTimeout(Duration.ofSeconds(600))
                    .setScheduleToCloseTimeout(Duration.ofMinutes(30))
                    .setRetryOptions(RetryOptions.newBuilder().setMaximumAttempts(3).build())
                    .build());

    @Override
    public Map<String, Object> run(Map<String, Object> request) {
        UUID commonId = uuid(request.get("commonAnalysisId"));
        try {
            persistence.markCommonReferenceAnalyzing(request);
            Map<String, Object> aiRequest = new LinkedHashMap<>();
            aiRequest.put("schemaVersion", CommonReferenceAnalysisTemporalContract.INPUT_VERSION);
            aiRequest.put("contractVersion", CommonReferenceAnalysisTemporalContract.INPUT_CONTRACT_VERSION);
            aiRequest.put("commonAnalysisId", request.get("commonAnalysisId"));
            aiRequest.put("sourceIds", request.get("sourceIds"));
            aiRequest.put("leaves", request.get("leaves"));
            aiRequest.put("workflowId", Workflow.getInfo().getWorkflowId());
            aiRequest.put("runId", Workflow.getInfo().getRunId());
            Map<String, Object> raw = ai.analyzeCommonReference(aiRequest);
            if (Workflow.getVersion(ENVELOPE_UNWRAP_VERSION_CHANGE_ID,
                    Workflow.DEFAULT_VERSION, ENVELOPE_UNWRAP_VERSION) == ENVELOPE_UNWRAP_VERSION) {
                raw = unwrapAiEnvelope(raw, commonId, request.get("sourceIds"), request.get("leaves"),
                        Workflow.getInfo().getWorkflowId(), Workflow.getInfo().getRunId());
            }
            Map<String, Object> persist = new LinkedHashMap<>();
            persist.put("schemaVersion", CommonReferenceAnalysisTemporalContract.PERSISTENCE_VERSION);
            persist.put("contractVersion", request.get("contractVersion"));
            persist.put("commonAnalysisId", request.get("commonAnalysisId"));
            persist.put("userId", request.get("userId"));
            persist.put("workflowId", Workflow.getInfo().getWorkflowId());
            persist.put("runId", Workflow.getInfo().getRunId());
            persist.put("attempt", 1);
            persist.put("idempotencyKey", request.get("idempotencyKey"));
            persist.put("requestHash", request.get("requestHash"));
            persist.put("plan", request.get("plan"));
            persist.put("sourceIds", request.get("sourceIds"));
            persist.put("result", raw);
            persist.put("leaves", request.get("leaves"));
            CommonReferenceAnalysisPersistenceAck ack = persistence.persistCommonReferenceResult(persist);
            return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION,
                    "commonAnalysisId", commonId, "resultStatus", ack.resultStatus());
        } catch (Throwable error) {
            Map<String, Object> failure = new LinkedHashMap<>(request);
            failure.put("runId", Workflow.getInfo().getRunId());
            failure.put("failure", error instanceof CanceledFailure ? "EXPIRED" : "INTERNAL");
            CommonReferenceAnalysisFailureAck ack = persistence.recordCommonReferenceFailure(failure);
            return Map.of("schemaVersion", CommonReferenceAnalysisTemporalContract.WORKFLOW_INPUT_VERSION,
                    "commonAnalysisId", commonId, "resultStatus", ack.resultStatus());
        }
    }

    private UUID uuid(Object value) {
        return value instanceof UUID id ? id : UUID.fromString(String.valueOf(value));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> unwrapAiEnvelope(Map<String, Object> envelope, UUID commonId,
                                                  Object expectedSourceIds, Object leaves,
                                                  String workflowId, String runId) {
        if (envelope == null || !AI_ENVELOPE_KEYS.equals(envelope.keySet())
                || !CommonReferenceAnalysisTemporalContract.AI_ACTIVITY_RESULT_VERSION.equals(envelope.get("schemaVersion"))
                || !CommonReferenceAnalysisTemporalContract.INPUT_CONTRACT_VERSION.equals(envelope.get("contractVersion"))
                || !commonId.equals(uuid(envelope.get("commonAnalysisId")))
                || !workflowId.equals(envelope.get("workflowId")) || !runId.equals(envelope.get("runId"))
                || !positiveIntegral(envelope.get("applicationAttempt"))) {
            throw new IllegalArgumentException("invalid common AI activity envelope");
        }
        List<UUID> expected = uuidList(expectedSourceIds);
        if (!expected.equals(uuidList(envelope.get("sourceIds"))) || !expected.equals(leafSourceIds(leaves))) {
            throw new IllegalArgumentException("common AI activity envelope source IDs are invalid");
        }
        if (!(envelope.get("result") instanceof Map<?, ?> rawResult)) {
            throw new IllegalArgumentException("common AI activity result is invalid");
        }
        Map<String, Object> result = (Map<String, Object>) rawResult;
        if (!CommonReferenceAnalysisTemporalContract.RAW_RESULT_VERSION.equals(result.get("schemaVersion"))) {
            throw new IllegalArgumentException("common AI nested result version is invalid");
        }
        return result;
    }

    private List<UUID> uuidList(Object value) {
        if (!(value instanceof List<?> values)) throw new IllegalArgumentException("common AI UUID list is invalid");
        return values.stream().map(this::uuid).toList();
    }

    @SuppressWarnings("unchecked")
    private List<UUID> leafSourceIds(Object value) {
        if (!(value instanceof List<?> leaves)) throw new IllegalArgumentException("common AI leaves are invalid");
        return leaves.stream().map(leaf -> {
            if (!(leaf instanceof Map<?, ?> map)) throw new IllegalArgumentException("common AI leaf is invalid");
            return uuid(((Map<String, Object>) map).get("sourceId"));
        }).toList();
    }

    private boolean positiveIntegral(Object value) {
        if (!(value instanceof Number number)) return false;
        double decimal = number.doubleValue();
        return Double.isFinite(decimal) && decimal > 0 && decimal == Math.rint(decimal);
    }

    @ActivityInterface
    public interface CommonReferenceAiActivities {
        @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.ANALYZE_COMMON_REFERENCE)
        Map<String, Object> analyzeCommonReference(Map<String, Object> request);
    }
}
