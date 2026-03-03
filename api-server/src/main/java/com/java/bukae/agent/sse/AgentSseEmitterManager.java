package com.java.bukae.agent.sse;

import com.java.bukae.agent.dto.AgentJobLogEvent;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import org.springframework.scheduling.annotation.Scheduled;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * [단방향 스트리밍(SSE) 메모리 스토어 매니저]
 * <p>
 * 특정 Job ID를 구독중인 Emitter 세션들을 메모리에 유지하고, 백엔드 이벤트를 브라우저로 밀어 넣습니다.
 * </p>
 */
@Slf4j
@Component
public class AgentSseEmitterManager {

    // K: JobId, V: 개별 Job 단위를 구독하는 유저의 Emitter
    // 1 User 가 여러 Job을 다룰 수 있으므로 사용자 ID가 아닌 Job ID를 기준으로 매핑
    private final Map<UUID, SseEmitter> emitters = new ConcurrentHashMap<>();

    // 30분 기본 타임아웃
    private static final Long DEFAULT_TIMEOUT = 60 * 1000L * 30;

    /**
     * 신규 Emitter 생성 및 보관 (구독 시작)
     */
    public SseEmitter connect(UUID jobId) {
        SseEmitter emitter = new SseEmitter(DEFAULT_TIMEOUT);

        this.emitters.put(jobId, emitter);

        // Emitter 내부 콜백 바인딩 (완료, 타임아웃, 에러 발생 시 메모리에서 삭제)
        emitter.onCompletion(() -> {
            log.info("[SSE] 연결 완료 처리 및 제거: JobID={}", jobId);
            this.emitters.remove(jobId);
        });

        emitter.onTimeout(() -> {
            log.warn("[SSE] 타임아웃 발생 및 제거: JobID={}", jobId);
            emitter.complete();
            this.emitters.remove(jobId);
        });

        emitter.onError((e) -> {
            log.error("[SSE] 연결 오류 발생 및 제거: JobID={}", jobId, e);
            emitter.completeWithError(e);
            this.emitters.remove(jobId);
        });

        // 최초 연결 시 (503 에러 방지용) 더미/연결성공 이벤트 1회 발송
        AgentJobLogEvent initEvent = AgentJobLogEvent.builder()
                .stage("INIT")
                .message("Agent 시스템과 실시간 통신이 연결되었습니다.")
                .build();

        sendToClient(jobId, "connect", initEvent);

        return emitter;
    }

    /**
     * 외부(서비스/리스너)에서 로그 푸시를 요청할 때 호출
     */
    public void broadcastLog(UUID jobId, String stage, String message) {
        AgentJobLogEvent logEvent = AgentJobLogEvent.builder()
                .stage(stage)
                .message(message)
                .build();

        sendToClient(jobId, "log", logEvent);
    }

    /**
     * Emitter로 데이터 전송 (Nginx 등을 거칠 때를 대비한 래핑)
     */
    private void sendToClient(UUID jobId, String eventName, Object data) {
        SseEmitter emitter = emitters.get(jobId);

        if (emitter != null) {
            try {
                emitter.send(SseEmitter.event()
                        .name(eventName)
                        .data(data));
            } catch (IOException e) {
                // 스트림 전송에 실패한 경우 죽은 커넥션으로 판단하여 맵에서 삭제
                log.error("[SSE] 클라이언트로 이벤트 전송 실패, 즉시 Emitter 폐기: JobID={}", jobId, e);
                this.emitters.remove(jobId);
            }
        } else {
            // 이벤트를 쏴야 하는데 현재 보고 있는 프론트 웹소켓/SSE 커넥션이 없는 경우
            // 백그라운드에서 진행 중이므로 굳이 에러내지 않고 패스
            log.debug("[SSE] 이벤트를 발송하려 했으나 활성화된 구독 채널이 없습니다. JobID={}, Msg={}", jobId, data);
        }
    }

    /**
     * [Nginx / 브라우저 타임아웃 방지용 Keep-Alive 더미 데이터 발송]
     * 30초마다 현재 연결된 모든 클라이언트에게 빈 데이터(공백 포맷)를 쏴서 연결을 지속시킵니다.
     */
    @Scheduled(fixedRate = 30000)
    public void sendKeepAlive() {
        if (emitters.isEmpty()) {
            return;
        }

        emitters.forEach((jobId, emitter) -> {
            try {
                // name 없이 비어있는 이벤트 전송
                emitter.send(SseEmitter.event()
                        .name("keep-alive")
                        .data("ping"));
            } catch (IOException e) {
                log.warn("[SSE] Keep-Alive 전송 중 끊어진 클라이언트 감지됨, 제거 처리: JobID={}", jobId);
                emitters.remove(jobId);
            }
        });
    }
}
