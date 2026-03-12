package com.java.bukae.agent.sse;

import com.java.bukae.agent.dto.event.AgentJobLogEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * [단방향 스트리밍(SSE) 세션 레지스트리]
 * <p>
 * 특정 Job ID를 구독 중인 SSE 세션들을 메모리에 유지하고, 백엔드 이벤트를 브라우저로 전달합니다.
 * </p>
 */
@Slf4j
@Component
public class AgentSseSessionRegistry {

    private static final Long DEFAULT_TIMEOUT = 60 * 1000L * 30;

    private final Map<UUID, Set<SseEmitter>> emitters = new ConcurrentHashMap<>();

    public SseEmitter connect(UUID jobId) {
        SseEmitter emitter = createEmitter();

        this.emitters.computeIfAbsent(jobId, ignored -> ConcurrentHashMap.newKeySet())
                .add(emitter);

        emitter.onCompletion(() -> {
            log.info("[SSE] 연결 완료 처리 및 제거: JobID={}", jobId);
            removeEmitter(jobId, emitter);
        });

        emitter.onTimeout(() -> {
            log.warn("[SSE] 타임아웃 발생 및 제거: JobID={}", jobId);
            emitter.complete();
            removeEmitter(jobId, emitter);
        });

        emitter.onError((e) -> {
            log.error("[SSE] 연결 오류 발생 및 제거: JobID={}", jobId, e);
            emitter.completeWithError(e);
            removeEmitter(jobId, emitter);
        });

        AgentJobLogEvent initEvent = AgentJobLogEvent.builder()
                .stage("INIT")
                .message("Agent 시스템과 실시간 통신이 연결되었습니다.")
                .eventType("SSE_CONNECTED")
                .status("connected")
                .summary("sse connected")
                .build();

        sendToEmitter(jobId, emitter, "connect", initEvent);

        return emitter;
    }

    public void broadcastLog(UUID jobId, String stage, String message) {
        AgentJobLogEvent logEvent = AgentJobLogEvent.builder()
                .stage(stage)
                .message(message)
                .build();

        broadcastLog(jobId, logEvent);
    }

    public void broadcastLog(UUID jobId, AgentJobLogEvent logEvent) {
        sendToClients(jobId, "log", logEvent);

        if (isTerminalStage(logEvent.getStage())) {
            completeSubscribers(jobId);
        }
    }

    private void sendToClients(UUID jobId, String eventName, Object data) {
        Set<SseEmitter> subscribers = emitters.get(jobId);

        if (subscribers == null || subscribers.isEmpty()) {
            log.debug("[SSE] 이벤트를 발송하려 했으나 활성화된 구독 채널이 없습니다. JobID={}, Msg={}", jobId, data);
            return;
        }

        subscribers.forEach(emitter -> sendToEmitter(jobId, emitter, eventName, data));
    }

    private void sendToEmitter(UUID jobId, SseEmitter emitter, String eventName, Object data) {
        try {
            emitter.send(SseEmitter.event()
                    .name(eventName)
                    .data(data));
        } catch (IOException e) {
            log.error("[SSE] 클라이언트로 이벤트 전송 실패, 즉시 Emitter 폐기: JobID={}", jobId, e);
            removeEmitter(jobId, emitter);
        }
    }

    @Scheduled(fixedRate = 30000)
    public void sendKeepAlive() {
        if (emitters.isEmpty()) {
            return;
        }

        emitters.forEach((jobId, subscribers) -> subscribers.forEach(emitter -> {
            try {
                emitter.send(SseEmitter.event().name("keep-alive").data("ping"));
            } catch (IOException e) {
                log.debug("[SSE] Keep-Alive 전송 실패, 세션 제거: JobID={}", jobId, e);
                removeEmitter(jobId, emitter);
            }
        }));
    }

    protected SseEmitter createEmitter() {
        return new SseEmitter(DEFAULT_TIMEOUT);
    }

    protected int getSubscriberCount(UUID jobId) {
        Set<SseEmitter> subscribers = emitters.get(jobId);
        return subscribers == null ? 0 : subscribers.size();
    }

    private void removeEmitter(UUID jobId, SseEmitter emitter) {
        Set<SseEmitter> subscribers = emitters.get(jobId);
        if (subscribers == null) {
            return;
        }

        subscribers.remove(emitter);
        if (subscribers.isEmpty()) {
            emitters.remove(jobId);
        }
    }

    private void completeSubscribers(UUID jobId) {
        Set<SseEmitter> subscribers = emitters.remove(jobId);
        if (subscribers == null) {
            return;
        }

        subscribers.forEach(SseEmitter::complete);
    }

    private boolean isTerminalStage(String stage) {
        return "COMPLETED".equalsIgnoreCase(stage) || "FAILED".equalsIgnoreCase(stage);
    }
}
