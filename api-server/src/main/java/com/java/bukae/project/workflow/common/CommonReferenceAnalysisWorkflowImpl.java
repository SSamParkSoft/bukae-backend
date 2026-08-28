package com.java.bukae.project.workflow.common;

import io.temporal.activity.ActivityInterface;
import io.temporal.activity.ActivityMethod;
import io.temporal.activity.ActivityOptions;
import io.temporal.common.RetryOptions;
import io.temporal.failure.CanceledFailure;
import io.temporal.workflow.Workflow;

import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public class CommonReferenceAnalysisWorkflowImpl implements CommonReferenceAnalysisWorkflow {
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

    @ActivityInterface
    public interface CommonReferenceAiActivities {
        @ActivityMethod(name = CommonReferenceAnalysisTemporalContract.ANALYZE_COMMON_REFERENCE)
        Map<String, Object> analyzeCommonReference(Map<String, Object> request);
    }
}
