package com.java.bukae.agent.sse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * [에이전트 로그 이벤트 수신기]
 * <p>
 * Ray Worker 등 외부 파이프라인에서 발행되는 RabbitMQ 상태 메시지(status_queue)를 수신하여,
 * SSE 매니저를 통해 특정 유저 브라우저로 로그를 브로드캐스트합니다.
 * </p>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class AgentLogListener {

    private final AgentSseEmitterManager sseEmitterManager;
    private final com.java.bukae.agent.service.AgentService agentService;
    private final ObjectMapper objectMapper;

    /**
     * 진행 상황 관련 메시지를 소비할 Listener 입니다.
     * (RabbitMQConfig에 정의된 agentStatusQueueName을 바라봅니다.)
     */
    @RabbitListener(queues = "${rabbitmq.agent.status.queue.name}")
    public void consumeStatusLog(String messageJson) {
        log.debug("[AgentLogListener] 상태 메시지 수신: {}", messageJson);

        try {
            JsonNode root = objectMapper.readTree(messageJson);

            // 필수 필드 파싱 (job_id 누락 시 무시)
            if (!root.has("job_id")) {
                log.warn("[AgentLogListener] 수신된 메시지에 job_id가 없습니다. 무시됨.");
                return;
            }

            UUID jobId = UUID.fromString(root.get("job_id").asText());
            String stage = root.has("stage") ? root.get("stage").asText() : "INFO";
            String logMessage = root.has("message") ? root.get("message").asText() : "처리 중입니다...";

            // 단계(Stage)가 COMPLETED 또는 FAILED 인 경우 DB 상태 확정
            // ANALYZING 단계에서도 Skeleton 파일 업로드 시 결과 맵에 merge 하도록 처리
            if ("COMPLETED".equalsIgnoreCase(stage)) {
                String guideUrl = root.has("guideUrl") ? root.get("guideUrl").asText() : null;
                String scriptUrl = root.has("scriptUrl") ? root.get("scriptUrl").asText() : null;
                agentService.updateJobResult(jobId, com.java.bukae.agent.entity.JobStatus.COMPLETED, null, null,
                        guideUrl, scriptUrl);
            } else if ("FAILED".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, com.java.bukae.agent.entity.JobStatus.FAILED, logMessage, null,
                        null, null);
            } else if ("ANALYZING".equalsIgnoreCase(stage) && root.has("skeletonUrl")) {
                String skeletonUrl = root.get("skeletonUrl").asText();
                agentService.updateJobResult(jobId, null, null, skeletonUrl, null, null);
            }

            // 프론트 웹소켓/SSE 채널로 Push
            sseEmitterManager.broadcastLog(jobId, stage, logMessage);

        } catch (Exception e) {
            log.error("[AgentLogListener] RabbitMQ 상태 메시지 파싱 및 처리 중 에러 발생: {}", messageJson, e);
        }
    }
}
