package com.java.bukae.agent.event;

import com.java.bukae.agent.service.AgentWorkflowStateService;
import com.java.bukae.agent.service.AgentHumanApprovalService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

@Slf4j
@Component
@DependsOn("agentControlTopologyInitializer")
@RequiredArgsConstructor
public class AgentControlMessageListener {

    private final AgentWorkflowStateService agentWorkflowStateService;
    private final AgentHumanApprovalService agentHumanApprovalService;

    @RabbitListener(queues = "${rabbitmq.agent.control.queue.name}")
    public void consumeControlMessage(Map<String, Object> payload) {
        Object rawJobId = readPayloadValue(payload, "job_id", "jobId");
        if (rawJobId == null) {
            throw new IllegalArgumentException("agent control payload missing job_id");
        }

        UUID jobId = UUID.fromString(rawJobId.toString());
        String messageId = readStringValue(payload, "message_id", "messageId");
        String eventType = readStringValue(payload, "event_type", "eventType");
        Long commandVersion = readLongValue(payload, "command_version", "commandVersion");

        if (agentWorkflowStateService.hasProcessedMessage(jobId, messageId)) {
            log.info("[AgentControlMessageListener] 중복 control 메시지를 무시합니다. jobId={}, messageId={}", jobId, messageId);
            return;
        }

        if (agentWorkflowStateService.isStaleCommandEvent(jobId, commandVersion)) {
            log.info("[AgentControlMessageListener] 오래된 control 메시지를 무시합니다. jobId={}, commandVersion={}, eventType={}",
                    jobId, commandVersion, eventType);
            return;
        }

        Long stateVersion = readLongValue(payload, "state_version", "stateVersion");
        String workflowVersion = readStringValue(payload, "workflow_version", "workflowVersion");
        String nodeName = readStringValue(payload, "node_name", "nodeName");
        String nodeStatus = readStringValue(payload, "node_status", "nodeStatus");
        String runId = readStringValue(payload, "run_id", "runId");
        String planningMode = readStringValue(payload, "planning_mode", "planningMode");
        String lastCheckpointStage = readStringValue(payload, "last_checkpoint_stage", "lastCheckpointStage");
        String payloadRef = readStringValue(payload, "payload_ref", "payloadRef");
        String summary = readStringValue(payload, "summary");
        Integer attempt = readIntegerValue(payload, "attempt");
        Integer latencyMs = readIntegerValue(payload, "latency_ms", "latencyMs");
        Integer leaseTtlSeconds = readIntegerValue(payload, "lease_ttl_seconds", "leaseTtlSeconds");
        String modelName = readStringValue(payload, "model_name", "modelName");
        String promptVersion = readStringValue(payload, "prompt_version", "promptVersion");
        String promptBundleVersion = readStringValue(payload, "prompt_bundle_version", "promptBundleVersion");
        String modelRouteVersion = readStringValue(payload, "model_route_version", "modelRouteVersion");
        String errorCode = readStringValue(payload, "error_code", "errorCode");

        Map<String, Object> snapshotPatch = extractStateSnapshot(payload);
        if (lastCheckpointStage != null) {
            snapshotPatch.put("lastCheckpointStage", lastCheckpointStage);
        }
        if (payloadRef != null) {
            snapshotPatch.put("payloadRef", payloadRef);
        }
        if (summary != null) {
            snapshotPatch.put("latestControlSummary", summary);
        }
        if (nodeName != null) {
            snapshotPatch.put("latestControlNode", nodeName);
        }
        if ("HEARTBEAT".equalsIgnoreCase(eventType)) {
            snapshotPatch.put("lastHeartbeatAt", LocalDateTime.now().toString());
        }
        if (leaseTtlSeconds != null) {
            snapshotPatch.put("leaseTtlSeconds", leaseTtlSeconds);
        }

        Map<String, Object> runMetadataPatch = new HashMap<>();
        putIfNotNull(runMetadataPatch, "run_id", runId);
        putIfNotNull(runMetadataPatch, "command_version", commandVersion);
        putIfNotNull(runMetadataPatch, "state_version", stateVersion);
        putIfNotNull(runMetadataPatch, "workflow_version", workflowVersion);
        putIfNotNull(runMetadataPatch, "planning_mode", planningMode);
        putIfNotNull(runMetadataPatch, "last_checkpoint_stage", lastCheckpointStage);
        putIfNotNull(runMetadataPatch, "last_heartbeat_at", snapshotPatch.get("lastHeartbeatAt"));
        putIfNotNull(runMetadataPatch, "lease_ttl_seconds", leaseTtlSeconds);
        putIfNotNull(runMetadataPatch, "last_event_type", eventType);
        putIfNotNull(runMetadataPatch, "node_name", nodeName);
        putIfNotNull(runMetadataPatch, "node_status", nodeStatus);
        putIfNotNull(runMetadataPatch, "attempt", attempt);
        putIfNotNull(runMetadataPatch, "latency_ms", latencyMs);
        putIfNotNull(runMetadataPatch, "model_name", modelName);
        putIfNotNull(runMetadataPatch, "prompt_version", promptVersion);
        putIfNotNull(runMetadataPatch, "prompt_bundle_version", promptBundleVersion);
        putIfNotNull(runMetadataPatch, "model_route_version", modelRouteVersion);
        putIfNotNull(runMetadataPatch, "error_code", errorCode);
        putIfNotNull(runMetadataPatch, "summary", summary);

        agentWorkflowStateService.recordControlEvent(
                jobId,
                eventType,
                messageId,
                commandVersion,
                stateVersion,
                workflowVersion,
                nodeName != null ? nodeName : lastCheckpointStage,
                snapshotPatch,
                runMetadataPatch
        );

        if ("HUMAN_APPROVAL_REQUIRED".equalsIgnoreCase(eventType) && runId != null) {
            agentHumanApprovalService.recordRequiredApproval(
                    UUID.fromString(runId),
                    jobId,
                    nodeName != null ? nodeName : "generic_approval",
                    summary
            );
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractStateSnapshot(Map<String, Object> payload) {
        Object rawSnapshot = readPayloadValue(payload, "state_snapshot", "stateSnapshot");
        if (rawSnapshot instanceof Map<?, ?> rawMap) {
            return new HashMap<>((Map<String, Object>) rawMap);
        }
        return new HashMap<>();
    }

    private Object readPayloadValue(Map<String, Object> payload, String... keys) {
        for (String key : keys) {
            if (payload.containsKey(key)) {
                return payload.get(key);
            }
        }
        return null;
    }

    private String readStringValue(Map<String, Object> payload, String... keys) {
        Object rawValue = readPayloadValue(payload, keys);
        return rawValue != null ? rawValue.toString() : null;
    }

    private Long readLongValue(Map<String, Object> payload, String... keys) {
        Object rawValue = readPayloadValue(payload, keys);
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(rawValue.toString());
    }

    private Integer readIntegerValue(Map<String, Object> payload, String... keys) {
        Object rawValue = readPayloadValue(payload, keys);
        if (rawValue == null) {
            return null;
        }
        if (rawValue instanceof Number number) {
            return number.intValue();
        }
        return Integer.parseInt(rawValue.toString());
    }

    private void putIfNotNull(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }
}
