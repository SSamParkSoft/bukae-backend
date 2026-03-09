package com.java.bukae.agent.event;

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
        log.debug("[AgentStatusMessageListener] 상태 메시지 수신: {}", payload);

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
        Long stateVersion = extractStateVersion(payload);
        Object rawQuestion = readPayloadValue(payload, "question", "currentQuestion");
        String currentQuestion = rawQuestion != null ? rawQuestion.toString() : null;
        Map<String, Object> stateSnapshot = extractStateSnapshot(payload);

        try {
            if (!agentService.shouldProcessStatusMessage(jobId, stage)) {
                return;
            }

            if (agentWorkflowStateService.isStaleStatusEvent(jobId, stateVersion)) {
                log.info("[AgentStatusMessageListener] 오래된 상태 메시지를 무시합니다. jobId={}, stateVersion={}, stage={}",
                        jobId, stateVersion, stage);
                return;
            }

            if (agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, stateVersion, stage)) {
                log.info("[AgentStatusMessageListener] 역순 상태 메시지를 무시합니다. jobId={}, stateVersion={}, stage={}",
                        jobId, stateVersion, stage);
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

            sseSessionRegistry.broadcastLog(jobId, stage, logMessage);
        } catch (Exception e) {
            log.error("[AgentStatusMessageListener] RabbitMQ 상태 메시지 처리 실패. payload={}", payload, e);
            throw e;
        }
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
}
