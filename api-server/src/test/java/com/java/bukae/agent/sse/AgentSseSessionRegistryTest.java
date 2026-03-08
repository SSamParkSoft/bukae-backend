package com.java.bukae.agent.sse;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Queue;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class AgentSseSessionRegistryTest {

    @Test
    @DisplayName("같은 job에 여러 SSE 구독자가 붙어도 모두 유지되고 브로드캐스트를 받는다")
    void connect_shouldKeepMultipleSubscribersPerJob() {
        UUID jobId = UUID.randomUUID();
        RecordingEmitter first = new RecordingEmitter();
        RecordingEmitter second = new RecordingEmitter();
        TestableAgentSseSessionRegistry registry = new TestableAgentSseSessionRegistry(first, second);

        registry.connect(jobId);
        registry.connect(jobId);
        registry.broadcastLog(jobId, "ANALYZING", "분석 중");

        assertThat(registry.getSubscriberCount(jobId)).isEqualTo(2);
        assertThat(first.getSentEvents()).hasSize(2);
        assertThat(second.getSentEvents()).hasSize(2);
    }

    @Test
    @DisplayName("한 구독자 전송이 실패해도 같은 job의 다른 구독자는 유지된다")
    void broadcast_shouldRemoveOnlyFailedEmitter() {
        UUID jobId = UUID.randomUUID();
        RecordingEmitter failed = new RecordingEmitter();
        failed.failOnSendAfter(2);
        RecordingEmitter healthy = new RecordingEmitter();
        TestableAgentSseSessionRegistry registry = new TestableAgentSseSessionRegistry(failed, healthy);

        registry.connect(jobId);
        registry.connect(jobId);

        registry.broadcastLog(jobId, "ANALYZING", "첫 로그");

        assertThat(registry.getSubscriberCount(jobId)).isEqualTo(1);

        registry.broadcastLog(jobId, "COMPLETED", "완료");

        assertThat(registry.getSubscriberCount(jobId)).isZero();
        assertThat(healthy.getSentEvents()).hasSize(3);
        assertThat(healthy.isCompleted()).isTrue();
    }

    @Test
    @DisplayName("terminal stage 브로드캐스트 후에는 해당 job의 모든 SSE 구독자를 정리한다")
    void broadcast_shouldCompleteAndClearSubscribers_whenTerminalStage() {
        UUID jobId = UUID.randomUUID();
        RecordingEmitter first = new RecordingEmitter();
        RecordingEmitter second = new RecordingEmitter();
        TestableAgentSseSessionRegistry registry = new TestableAgentSseSessionRegistry(first, second);

        registry.connect(jobId);
        registry.connect(jobId);

        registry.broadcastLog(jobId, "COMPLETED", "완료");

        assertThat(registry.getSubscriberCount(jobId)).isZero();
        assertThat(first.isCompleted()).isTrue();
        assertThat(second.isCompleted()).isTrue();
    }

    private static class TestableAgentSseSessionRegistry extends AgentSseSessionRegistry {
        private final Queue<RecordingEmitter> emitters = new ArrayDeque<>();

        private TestableAgentSseSessionRegistry(RecordingEmitter... emitters) {
            this.emitters.addAll(List.of(emitters));
        }

        @Override
        protected SseEmitter createEmitter() {
            return emitters.remove();
        }
    }

    private static class RecordingEmitter extends SseEmitter {
        private final List<Object> sentEvents = new ArrayList<>();
        private int failOnSendNumber = Integer.MAX_VALUE;
        private int sendCount = 0;
        private boolean completed;

        private RecordingEmitter() {
            super(30_000L);
        }

        void failOnSendAfter(int sendNumber) {
            this.failOnSendNumber = sendNumber;
        }

        List<Object> getSentEvents() {
            return sentEvents;
        }

        boolean isCompleted() {
            return completed;
        }

        @Override
        public synchronized void send(SseEventBuilder builder) throws IOException {
            sendCount++;
            if (sendCount >= failOnSendNumber) {
                throw new IOException("simulated send failure");
            }
            sentEvents.add(builder);
        }

        @Override
        public synchronized void complete() {
            this.completed = true;
            super.complete();
        }
    }
}
