package com.java.bukae.agent.event;

import com.java.bukae.agent.dto.event.AgentJobLogEvent;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.service.AgentWorkflowStateService;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.UUID;

/**
 * [에이전트 상태 메시지 수신기]
 * <p>
 * RabbitMQ status queue에서 전달된 상태 메시지를 소비하여 DB 상태를 갱신하고,
 * 필요한 경우 SSE 채널로 진행 상황을 브로드캐스트합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentStatusMessageListener {

    private final AgentSseSessionRegistry sseSessionRegistry;
    private final AgentService agentService;
    private final AgentWorkflowStateService agentWorkflowStateService;

    @RabbitListener(queues = "${rabbitmq.agent.status.queue.name}")
    public void consumeStatusMessage(Map<String, Object> payload) {
        log.debug("[AgentStatusMessageListener] 상태 메시지 수신: {}", summarizePayload(payload));

        if (readPayloadValue(payload, "job_id", "jobId") == null) {
            throw new IllegalArgumentException("agent status payload missing job_id");
        }

        UUID jobId = UUID.fromString(readPayloadValue(payload, "job_id", "jobId").toString());
        String stage = readPayloadValue(payload, "stage") != null ? readPayloadValue(payload, "stage").toString() : "INFO";
        String logMessage = readPayloadValue(payload, "message") != null
                ? readPayloadValue(payload, "message").toString()
                : "처리 중입니다...";
        Object rawMessageId = readPayloadValue(payload, "message_id", "messageId");
        String messageId = rawMessageId != null ? rawMessageId.toString() : null;
        Long commandVersion = extractCommandVersion(payload);
        Long stateVersion = extractStateVersion(payload);
        Long orderingVersion = commandVersion != null ? commandVersion : stateVersion;
        Object rawQuestion = readPayloadValue(payload, "question", "currentQuestion");
        String currentQuestion = rawQuestion != null ? rawQuestion.toString() : null;
        Map<String, Object> stateSnapshot = extractStateSnapshot(payload);

        try {
            if (!agentService.shouldProcessStatusMessage(jobId, stage)) {
                return;
            }

            if (agentWorkflowStateService.isStaleStatusEvent(jobId, orderingVersion)) {
                log.info("[AgentStatusMessageListener] 오래된 상태 메시지를 무시합니다. jobId={}, version={}, stage={}",
                        jobId, orderingVersion, stage);
                return;
            }

            if (agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, orderingVersion, stage)) {
                log.info("[AgentStatusMessageListener] 역순 상태 메시지를 무시합니다. jobId={}, version={}, stage={}",
                        jobId, orderingVersion, stage);
                return;
            }

            if (agentWorkflowStateService.hasProcessedMessage(jobId, messageId)) {
                log.info("[AgentStatusMessageListener] 중복 상태 메시지를 무시합니다. jobId={}, messageId={}", jobId, messageId);
                return;
            }

            JobStatus nextJobStatus = resolveJobStatus(jobId, stage);
            if ("COMPLETED".equalsIgnoreCase(stage)) {
                String guideUrl = readStringValue(payload, "guideUrl", "guide_url");
                String scriptUrl = readStringValue(payload, "scriptUrl", "script_url");
                agentService.updateJobResult(jobId, JobStatus.COMPLETED, null, null, guideUrl, scriptUrl);
                if (guideUrl != null) {
                    stateSnapshot.put("guideUrl", guideUrl);
                }
                if (scriptUrl != null) {
                    stateSnapshot.put("scriptUrl", scriptUrl);
                }
            } else if ("FAILED".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, JobStatus.FAILED, logMessage, null, null, null);
            } else if ("ANALYZING".equalsIgnoreCase(stage) && readPayloadValue(payload, "skeletonUrl", "skeleton_url") != null) {
                String skeletonUrl = readStringValue(payload, "skeletonUrl", "skeleton_url");
                agentService.updateJobResult(jobId, JobStatus.ANALYZING, null, skeletonUrl, null, null);
                stateSnapshot.put("skeletonUrl", skeletonUrl);
            } else {
                agentService.updateJobResult(jobId, nextJobStatus, null, null, null, null);
            }

            agentWorkflowStateService.recordStatusEvent(
                    jobId,
                    stage,
                    messageId,
                    logMessage,
                    nextJobStatus,
                    currentQuestion,
                    stateSnapshot
            );

            sseSessionRegistry.broadcastLog(jobId, buildSseEvent(stage, logMessage, payload));
        } catch (Exception e) {
            log.error("[AgentStatusMessageListener] RabbitMQ 상태 메시지 처리 실패. payload={}", summarizePayload(payload), e);
            throw e;
        }
    }

    private String summarizePayload(Map<String, Object> payload) {
        String jobId = readStringValue(payload, "job_id", "jobId");
        String stage = readStringValue(payload, "stage");
        String eventType = readStringValue(payload, "event_type", "eventType");
        String messageId = readStringValue(payload, "message_id", "messageId");
        String runId = readStringValue(payload, "run_id", "runId");
        String nodeName = readStringValue(payload, "node_name", "nodeName");
        String question = readStringValue(payload, "question", "currentQuestion");
        Map<String, Object> stateSnapshot = extractStateSnapshot(payload);
        String message = abbreviate(readStringValue(payload, "message"), 120);
        String summary = abbreviate(readStringValue(payload, "summary"), 120);

        return String.format(
                "{jobId=%s, stage=%s, eventType=%s, messageId=%s, runId=%s, node=%s, message=%s, summary=%s, question=%s, hasStateSnapshot=%s, stateSnapshotKeys=%d}",
                nullToDash(jobId),
                nullToDash(stage),
                nullToDash(eventType),
                nullToDash(messageId),
                nullToDash(runId),
                nullToDash(nodeName),
                nullToDash(message),
                nullToDash(summary),
                nullToDash(abbreviate(question, 80)),
                !stateSnapshot.isEmpty(),
                stateSnapshot.size()
        );
    }

    private String abbreviate(String value, int maxLength) {
        if (value == null || value.isBlank()) {
            return null;
        }
        if (value.length() <= maxLength) {
            return value;
        }
        return value.substring(0, Math.max(0, maxLength - 3)) + "...";
    }

    private String nullToDash(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    private AgentJobLogEvent buildSseEvent(String stage, String logMessage, Map<String, Object> payload) {
        String eventType = readStringValue(payload, "event_type", "eventType");
        String runId = readStringValue(payload, "run_id", "runId");
        String node = readStringValue(payload, "node_name", "nodeName");
        Integer attempt = readIntegerValue(payload, "attempt");
        String nodeStatus = readStringValue(payload, "node_status", "nodeStatus");
        String payloadRef = readStringValue(payload, "payload_ref", "payloadRef");
        String summary = readStringValue(payload, "summary");
        String skeletonUrl = readStringValue(payload, "skeletonUrl", "skeleton_url");
        Map<String, Object> stateSnapshot = extractStateSnapshot(payload);

        return AgentJobLogEvent.builder()
                .stage(stage)
                .message(logMessage)
                .eventType(eventType != null ? eventType : "STATUS_UPDATE")
                .node(node)
                .runId(runId)
                .attempt(attempt)
                .status(nodeStatus != null ? nodeStatus : normalizeSseStatus(stage))
                .payloadRef(payloadRef != null ? payloadRef : inferPayloadRef(payload))
                .summary(summary != null ? summary : logMessage)
                .stateSnapshot(stateSnapshot.isEmpty() ? null : stateSnapshot)
                .skeletonUrl(skeletonUrl)
                .build();
    }

    private String normalizeSseStatus(String stage) {
        return switch (stage.toUpperCase()) {
            case "COMPLETED" -> "completed";
            case "FAILED" -> "failed";
            case "INTERVIEW_PENDING" -> "waiting_user_input";
            default -> "progress";
        };
    }

    private String inferPayloadRef(Map<String, Object> payload) {
        return readPayloadValue(payload, "state_snapshot", "stateSnapshot") != null ? "state_snapshot" : null;
    }

    private JobStatus resolveJobStatus(UUID jobId, String stage) {
        return switch (stage.toUpperCase()) {
            case "INIT", "SOURCING", "SOURCING_DONE" -> JobStatus.SOURCING;
            case "ANALYZING", "VIDEO_ANALYZED" -> JobStatus.ANALYZING;
            case "INTERVIEW_PENDING" -> JobStatus.WAITING_USER_INTERVIEW;
            case "COMPLETED" -> JobStatus.COMPLETED;
            case "FAILED" -> JobStatus.FAILED;
            default -> agentWorkflowStateService.getByJobId(jobId).getJobStatus();
        };
    }

    private Long extractStateVersion(Map<String, Object> payload) {
        Object rawStateVersion = readPayloadValue(payload, "state_version", "stateVersion");
        if (rawStateVersion == null) {
            return null;
        }
        if (rawStateVersion instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(rawStateVersion.toString());
    }

    private Long extractCommandVersion(Map<String, Object> payload) {
        Object rawCommandVersion = readPayloadValue(payload, "command_version", "commandVersion");
        if (rawCommandVersion == null) {
            return null;
        }
        if (rawCommandVersion instanceof Number number) {
            return number.longValue();
        }
        return Long.parseLong(rawCommandVersion.toString());
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> extractStateSnapshot(Map<String, Object> payload) {
        Object rawSnapshot = readPayloadValue(payload, "state_snapshot", "stateSnapshot");
        if (rawSnapshot instanceof Map<?, ?> rawMap) {
            return new java.util.HashMap<>((Map<String, Object>) rawMap);
        }
        return new java.util.HashMap<>();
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
}
