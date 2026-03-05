package com.java.bukae.agent.sse;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.util.Map;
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

    /**
     * 진행 상황 관련 메시지를 소비할 Listener 입니다.
     * (RabbitMQConfig에 정의된 agentStatusQueueName을 바라봅니다.)
     */
    @RabbitListener(queues = "${rabbitmq.agent.status.queue.name}")
    public void consumeStatusLog(Map<String, Object> payload) {
        log.debug("[AgentLogListener] 상태 메시지 수신: {}", payload);

        try {
            // 필수 필드 파싱 (job_id 누락 시 무시)
            if (!payload.containsKey("job_id")) {
                log.warn("[AgentLogListener] 수신된 메시지에 job_id가 없습니다. 무시됨.");
                return;
            }

            UUID jobId = UUID.fromString(payload.get("job_id").toString());
            String stage = payload.containsKey("stage") ? payload.get("stage").toString() : "INFO";
            String logMessage = payload.containsKey("message") ? payload.get("message").toString() : "처리 중입니다...";

            // 단계(Stage)가 COMPLETED 또는 FAILED 인 경우 DB 상태 확정
            // ANALYZING 단계에서도 Skeleton 파일 업로드 시 결과 맵에 merge 하도록 처리
            if ("COMPLETED".equalsIgnoreCase(stage)) {
                String guideUrl = payload.containsKey("guideUrl") ? payload.get("guideUrl").toString() : null;
                String scriptUrl = payload.containsKey("scriptUrl") ? payload.get("scriptUrl").toString() : null;
                agentService.updateJobResult(jobId, com.java.bukae.agent.entity.JobStatus.COMPLETED, null, null,
                        guideUrl, scriptUrl);
            } else if ("FAILED".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, com.java.bukae.agent.entity.JobStatus.FAILED, logMessage, null,
                        null, null);
            } else if ("ANALYZING".equalsIgnoreCase(stage) && payload.containsKey("skeletonUrl")) {
                String skeletonUrl = payload.get("skeletonUrl").toString();
                agentService.updateJobResult(jobId, null, null, skeletonUrl, null, null);
            } else if ("INTERVIEW_PENDING".equalsIgnoreCase(stage)) {
                agentService.updateJobResult(jobId, com.java.bukae.agent.entity.JobStatus.WAITING_USER_INTERVIEW, null,
                        null, null, null);
            }

            // 프론트 웹소켓/SSE 채널로 Push
            sseEmitterManager.broadcastLog(jobId, stage, logMessage);

        } catch (Exception e) {
            log.error("[AgentLogListener] RabbitMQ 상태 메시지 파싱 및 처리 중 에러 발생: {}", payload, e);
        }
    }
}
