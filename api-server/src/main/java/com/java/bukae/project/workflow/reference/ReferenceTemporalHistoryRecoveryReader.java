package com.java.bukae.project.workflow.reference;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.project.workflow.ReferenceRecoveryProperties;
import io.temporal.api.common.v1.WorkflowExecution;
import io.temporal.api.enums.v1.HistoryEventFilterType;
import io.temporal.api.history.v1.HistoryEvent;
import io.temporal.api.workflowservice.v1.GetWorkflowExecutionHistoryRequest;
import io.temporal.api.workflowservice.v1.GetWorkflowExecutionHistoryResponse;
import io.temporal.serviceclient.WorkflowServiceStubs;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Read-only Temporal evidence boundary. Raw history never leaves this class;
 * a deployed evidence runner can provide the canonical allowlisted result.
 */
@Component
public class ReferenceTemporalHistoryRecoveryReader {
    private final ObjectProvider<WorkflowServiceStubs> workflowServiceStubs;
    private final ReferenceRecoveryProperties properties;
    private final ObjectMapper objectMapper;

    public ReferenceTemporalHistoryRecoveryReader(ObjectProvider<WorkflowServiceStubs> workflowServiceStubs) {
        this.workflowServiceStubs = workflowServiceStubs;
        this.properties = new ReferenceRecoveryProperties();
        this.objectMapper = new ObjectMapper();
    }

    @Autowired
    public ReferenceTemporalHistoryRecoveryReader(ObjectProvider<WorkflowServiceStubs> workflowServiceStubs,
                                                  ReferenceRecoveryProperties properties,
                                                  ObjectMapper objectMapper) {
        this.workflowServiceStubs = workflowServiceStubs;
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    public Optional<ReferenceRecoveryEvidence> read(UUID referenceAnalysisId, UUID creditEventId,
                                                    String expectedPayloadSha256) {
        if (referenceAnalysisId == null || creditEventId == null
                || expectedPayloadSha256 == null
                || !expectedPayloadSha256.matches("[A-Fa-f0-9]{64}")) {
            return Optional.empty();
        }
        WorkflowServiceStubs stubs = workflowServiceStubs.getIfAvailable();
        if (stubs == null) return Optional.empty();

        try {
            List<HistoryEvent> history = readHistory(stubs, referenceAnalysisId);
            Map<Long, Map<String, Object>> scheduledInputs = new HashMap<>();
            Map<Long, Map<String, Object>> completedResults = new HashMap<>();
            for (HistoryEvent event : history) {
                if (event.hasActivityTaskScheduledEventAttributes()
                        && event.getActivityTaskScheduledEventAttributes().hasInput()) {
                    Map<String, Object> input = decode(event.getActivityTaskScheduledEventAttributes().getInput());
                    scheduledInputs.put(event.getEventId(), input);
                } else if (event.hasActivityTaskCompletedEventAttributes()
                        && event.getActivityTaskCompletedEventAttributes().hasResult()) {
                    completedResults.put(
                            event.getActivityTaskCompletedEventAttributes().getScheduledEventId(),
                            decode(event.getActivityTaskCompletedEventAttributes().getResult()));
                }
            }

            Map<String, Object> persistenceInput = scheduledInputs.values().stream()
                    .filter(input -> ReferenceIntelligenceTemporalContract.PERSIST_REFERENCE_ANALYSIS_RESULT
                            .equals(input.get("activityType"))
                            || ReferenceIntelligenceTemporalContract.PERSIST_ANALYSIS_PAYLOAD_VERSION
                            .equals(input.get("schemaVersion")))
                    .filter(input -> referenceAnalysisId.toString().equals(String.valueOf(input.get("referenceAnalysisId"))))
                    .findFirst().orElse(null);
            if (persistenceInput == null) return Optional.empty();

            Map<String, Object> result = objectMap(persistenceInput.get("result"));
            if (result == null || !referenceAnalysisId.toString().equals(String.valueOf(result.get("referenceAnalysisId")))
                    && result.get("referenceAnalysisId") != null) {
                return Optional.empty();
            }
            String digest = digest(result);
            if (!expectedPayloadSha256.equalsIgnoreCase(digest)) return Optional.empty();

            UUID sourceId = uuid(persistenceInput.get("sourceId"));
            UUID userId = uuid(persistenceInput.get("userId"));
            UUID persistenceAckId = uuid(persistenceInput.get("persistenceAckId"));
            if (sourceId == null || userId == null || persistenceAckId == null) return Optional.empty();
            List<Map<String, Object>> timecodes = objectList(persistenceInput.get("timecodes"));
            return Optional.of(new ReferenceRecoveryEvidence(
                    referenceAnalysisId, sourceId, userId, creditEventId, digest, result,
                    decimal(persistenceInput.get("durationSec")), timecodes, persistenceAckId,
                    string(result.get("thumbnailStorageKey"))));
        } catch (RuntimeException failure) {
            return Optional.empty();
        }
    }

    private List<HistoryEvent> readHistory(WorkflowServiceStubs stubs, UUID referenceAnalysisId) {
        List<HistoryEvent> events = new ArrayList<>();
        com.google.protobuf.ByteString pageToken = com.google.protobuf.ByteString.EMPTY;
        do {
            GetWorkflowExecutionHistoryRequest request = GetWorkflowExecutionHistoryRequest.newBuilder()
                    .setNamespace(properties.getNamespace())
                    .setExecution(WorkflowExecution.newBuilder()
                            .setWorkflowId(ReferenceIntelligenceTemporalContract.WORKFLOW_ID_PREFIX + referenceAnalysisId)
                            .build())
                    .setMaximumPageSize(1000)
                    .setNextPageToken(pageToken)
                    .setWaitNewEvent(false)
                    .setHistoryEventFilterType(HistoryEventFilterType.HISTORY_EVENT_FILTER_TYPE_ALL_EVENT)
                    .setSkipArchival(false)
                    .build();
            GetWorkflowExecutionHistoryResponse response = stubs.blockingStub().getWorkflowExecutionHistory(request);
            if (!response.hasHistory()) return events;
            events.addAll(response.getHistory().getEventsList());
            pageToken = response.getNextPageToken();
        } while (!pageToken.isEmpty());
        return events;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> decode(io.temporal.api.common.v1.Payloads payloads) {
        Object value = io.temporal.common.converter.DataConverter.getDefaultInstance()
                .fromPayloads(0, Optional.of(payloads), Map.class, Map.class);
        return value instanceof Map<?, ?> map ? objectMap(map) : Map.of();
    }

    private Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) return null;
        Map<String, Object> result = new LinkedHashMap<>();
        map.forEach((key, item) -> result.put(String.valueOf(key), item));
        return result;
    }

    private List<Map<String, Object>> objectList(Object value) {
        if (!(value instanceof List<?> list)) return List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (Object item : list) {
            Map<String, Object> map = objectMap(item);
            if (map == null) return List.of();
            result.add(map);
        }
        return result;
    }

    private String digest(Map<String, Object> result) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(objectMapper.writeValueAsString(result).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception failure) {
            throw new IllegalStateException("reference recovery payload digest failed", failure);
        }
    }

    private UUID uuid(Object value) {
        try {
            return value == null ? null : UUID.fromString(String.valueOf(value));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private java.math.BigDecimal decimal(Object value) {
        try {
            return value == null ? null : new java.math.BigDecimal(String.valueOf(value));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }
}
