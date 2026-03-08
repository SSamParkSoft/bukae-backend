package com.java.bukae.agent.event;

import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentService;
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

    @RabbitListener(queues = "${rabbitmq.agent.status.queue.name}")
    public void consumeStatusMessage(Map<String, Object> payload) {
        log.debug("[AgentStatusMessageListener] 상태 메시지 수신: {}", payload);

        if (!payload.containsKey("job_id")) {
            throw new IllegalArgumentException("agent status payload missing job_id");
        }

        UUID jobId = UUID.fromString(payload.get("job_id").toString());
        String stage = payload.containsKey("stage") ? payload.get("stage").toString() : "INFO";
        String logMessage = payload.containsKey("message") ? payload.get("message").toString() : "처리 중입니다...";

        try {
            if (!agentService.shouldProcessStatusMessage(jobId, stage)) {
                return;
            }

            if ("COMPLETED".equalsIgnoreCase(stage)) {
                String guideUrl = payload.containsKey("guideUrl") ? payload.get("guideUrl").toString() : null;
                String scriptUrl = payload.containsKey("scriptUrl") ? payload.get("scriptUrl").toString() : null;
                agentService.updateJobResult(jobId, JobStatus.COMPLETED, null, null, guideUrl, scriptUrl);
            } else if ("FAILED".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, JobStatus.FAILED, logMessage, null, null, null);
            } else if ("ANALYZING".equalsIgnoreCase(stage) && payload.containsKey("skeletonUrl")) {
                String skeletonUrl = payload.get("skeletonUrl").toString();
                agentService.updateJobResult(jobId, null, null, skeletonUrl, null, null);
            } else if ("INTERVIEW_PENDING".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, JobStatus.WAITING_USER_INTERVIEW, null, null, null, null);
            }

            sseSessionRegistry.broadcastLog(jobId, stage, logMessage);
        } catch (Exception e) {
            log.error("[AgentStatusMessageListener] RabbitMQ 상태 메시지 처리 실패. payload={}", payload, e);
            throw e;
        }
    }
}
