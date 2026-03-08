package com.java.bukae.agent.event;

import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.sse.AgentSseSessionRegistry;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class AgentStatusMessageListenerTest {

    @Mock
    private AgentSseSessionRegistry sseSessionRegistry;

    @Mock
    private AgentService agentService;

    @InjectMocks
    private AgentStatusMessageListener agentStatusMessageListener;

    @Test
    @DisplayName("COMPLETED 상태 메시지는 DB 갱신 후 SSE 브로드캐스트를 수행한다")
    void consumeStatusMessage_shouldUpdateAndBroadcast_whenCompleted() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "stage", "COMPLETED",
                "message", "완료되었습니다",
                "guideUrl", "https://cdn/guide.json",
                "scriptUrl", "https://cdn/script.md");

        given(agentService.shouldProcessStatusMessage(jobId, "COMPLETED")).willReturn(true);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "COMPLETED");
        verify(agentService).updateJobResult(jobId, JobStatus.COMPLETED, null, null,
                "https://cdn/guide.json", "https://cdn/script.md");
        verify(sseSessionRegistry).broadcastLog(jobId, "COMPLETED", "완료되었습니다");
    }

    @Test
    @DisplayName("ANALYZING + skeletonUrl 메시지는 결과 데이터만 병합한다")
    void consumeStatusMessage_shouldMergeSkeleton_whenAnalyzingWithSkeletonUrl() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "stage", "ANALYZING",
                "message", "분석 중입니다",
                "skeletonUrl", "https://cdn/skeleton.json");

        given(agentService.shouldProcessStatusMessage(jobId, "ANALYZING")).willReturn(true);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "ANALYZING");
        verify(agentService).updateJobResult(jobId, null, null, "https://cdn/skeleton.json", null, null);
        verify(sseSessionRegistry).broadcastLog(jobId, "ANALYZING", "분석 중입니다");
    }

    @Test
    @DisplayName("이미 종료된 Job의 지연 메시지는 DB 갱신과 SSE 브로드캐스트 없이 무시한다")
    void consumeStatusMessage_shouldIgnoreLateMessage_whenJobAlreadyTerminal() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "stage", "ANALYZING",
                "message", "늦게 도착한 분석 로그",
                "skeletonUrl", "https://cdn/skeleton.json");

        given(agentService.shouldProcessStatusMessage(jobId, "ANALYZING")).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "ANALYZING");
        verifyNoInteractions(sseSessionRegistry);
        verify(agentService, org.mockito.Mockito.never())
                .updateJobResult(jobId, null, null, "https://cdn/skeleton.json", null, null);
    }

    @Test
    @DisplayName("job_id가 누락된 메시지는 예외를 던져 재시도 또는 DLQ로 넘긴다")
    void consumeStatusMessage_shouldThrow_whenJobIdMissing() {
        Map<String, Object> payload = Map.of(
                "stage", "FAILED",
                "message", "job id 없음");

        assertThatThrownBy(() -> agentStatusMessageListener.consumeStatusMessage(payload))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("job_id");

        verifyNoInteractions(agentService, sseSessionRegistry);
    }

    @Test
    @DisplayName("DB 반영 실패는 예외를 삼키지 않고 상위로 전파한다")
    void consumeStatusMessage_shouldRethrow_whenAgentServiceFails() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "stage", "FAILED",
                "message", "실패했습니다");

        given(agentService.shouldProcessStatusMessage(jobId, "FAILED")).willReturn(true);

        doThrow(new RuntimeException("DB sync failed"))
                .when(agentService)
                .updateJobResult(eq(jobId), eq(JobStatus.FAILED), eq("실패했습니다"), eq(null), eq(null), eq(null));

        assertThatThrownBy(() -> agentStatusMessageListener.consumeStatusMessage(payload))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("DB sync failed");
    }
}
