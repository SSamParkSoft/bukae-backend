package com.java.bukae.agent.event;

import com.java.bukae.agent.dto.event.AgentJobLogEvent;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.service.AgentService;
import com.java.bukae.agent.service.AgentWorkflowStateService;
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
import static org.mockito.ArgumentMatchers.argThat;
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

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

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
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "COMPLETED")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, null)).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "COMPLETED");
        verify(agentService).updateJobResult(jobId, JobStatus.COMPLETED, null, null,
                "https://cdn/guide.json", "https://cdn/script.md");
        verify(agentWorkflowStateService).recordStatusEvent(
                jobId, "COMPLETED", null, "완료되었습니다", JobStatus.COMPLETED, null,
                java.util.Map.of(
                        "guideUrl", "https://cdn/guide.json",
                        "scriptUrl", "https://cdn/script.md"
                ));
        verify(sseSessionRegistry).broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && "COMPLETED".equals(logEvent.getStage())
                        && "완료되었습니다".equals(logEvent.getMessage())
                        && "STATUS_UPDATE".equals(logEvent.getEventType())
                        && "completed".equals(logEvent.getStatus())
                        && "완료되었습니다".equals(logEvent.getSummary())
        ));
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
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "ANALYZING")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, null)).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "ANALYZING");
        verify(agentService).updateJobResult(jobId, JobStatus.ANALYZING, null, "https://cdn/skeleton.json", null, null);
        verify(agentWorkflowStateService).recordStatusEvent(
                jobId, "ANALYZING", null, "분석 중입니다", JobStatus.ANALYZING, null,
                java.util.Map.of("skeletonUrl", "https://cdn/skeleton.json"));
        verify(sseSessionRegistry).broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && "ANALYZING".equals(logEvent.getStage())
                        && "분석 중입니다".equals(logEvent.getMessage())
                        && "progress".equals(logEvent.getStatus())
                        && "분석 중입니다".equals(logEvent.getSummary())
        ));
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
        verifyNoInteractions(sseSessionRegistry, agentWorkflowStateService);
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

        verifyNoInteractions(agentService, agentWorkflowStateService, sseSessionRegistry);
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
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "FAILED")).willReturn(false);

        doThrow(new RuntimeException("DB sync failed"))
                .when(agentService)
                .updateJobResult(eq(jobId), eq(JobStatus.FAILED), eq("실패했습니다"), eq(null), eq(null), eq(null));

        assertThatThrownBy(() -> agentStatusMessageListener.consumeStatusMessage(payload))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("DB sync failed");
    }

    @Test
    @DisplayName("이미 처리한 message_id의 상태 메시지는 중복 반영하지 않는다")
    void consumeStatusMessage_shouldIgnoreDuplicateMessageId() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-1",
                "stage", "COMPLETED",
                "message", "완료되었습니다",
                "guideUrl", "https://cdn/guide.json",
                "scriptUrl", "https://cdn/script.md");

        given(agentService.shouldProcessStatusMessage(jobId, "COMPLETED")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "COMPLETED")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, "msg-1")).willReturn(true);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).shouldProcessStatusMessage(jobId, "COMPLETED");
        verify(agentWorkflowStateService).hasProcessedMessage(jobId, "msg-1");
        verifyNoInteractions(sseSessionRegistry);
        verify(agentService, org.mockito.Mockito.never())
                .updateJobResult(jobId, JobStatus.COMPLETED, null, null, "https://cdn/guide.json", "https://cdn/script.md");
    }

    @Test
    @DisplayName("state_snapshot이 포함된 상태 메시지는 workflow state에 함께 병합한다")
    void consumeStatusMessage_shouldMergeIncomingStateSnapshot() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-2",
                "stage", "INTERVIEW_PENDING",
                "message", "질문",
                "question", "질문",
                "state_snapshot", Map.of(
                        "currentQuestion", "질문",
                        "chatHistory", java.util.List.of(Map.of("role", "assistant", "content", "질문"))
                )
        );

        given(agentService.shouldProcessStatusMessage(jobId, "INTERVIEW_PENDING")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "INTERVIEW_PENDING")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, "msg-2")).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentWorkflowStateService).recordStatusEvent(
                jobId,
                "INTERVIEW_PENDING",
                "msg-2",
                "질문",
                JobStatus.WAITING_USER_INTERVIEW,
                "질문",
                Map.of(
                        "currentQuestion", "질문",
                        "chatHistory", java.util.List.of(Map.of("role", "assistant", "content", "질문"))
                )
        );
        verify(sseSessionRegistry).broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && "STATUS_UPDATE".equals(logEvent.getEventType())
                        && "waiting_user_input".equals(logEvent.getStatus())
                        && "state_snapshot".equals(logEvent.getPayloadRef())
                        && "질문".equals(logEvent.getSummary())
                        && logEvent.getStateSnapshot() != null
                        && "질문".equals(logEvent.getStateSnapshot().get("currentQuestion"))
        ));
    }

    @Test
    @DisplayName("인터뷰 snapshot 계약 필드는 listener를 거쳐도 그대로 보존된다")
    void consumeStatusMessage_shouldPreserveInterviewSnapshotContractFields() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-contract",
                "stage", "INTERVIEW_PENDING",
                "message", "상품 이름을 알려주세요.",
                "question", "상품 이름을 알려주세요.",
                "state_snapshot", Map.of(
                        "currentQuestion", "상품 이름을 알려주세요.",
                        "conversationMode", "slot_collection",
                        "questionType", "phase1_product",
                        "targetSlots", java.util.List.of("product_name"),
                        "pendingConfirmation", Map.of("slot", "product_name"),
                        "decisionCards", java.util.List.of(Map.of("slot", "product_name", "priority", "high")),
                        "openDecisions", java.util.List.of("product_name", "core_message"),
                        "interviewTurnIndex", 2,
                        "approvedBrief", false
                )
        );

        given(agentService.shouldProcessStatusMessage(jobId, "INTERVIEW_PENDING")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, null)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, null, "INTERVIEW_PENDING")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, "msg-contract")).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentWorkflowStateService).recordStatusEvent(
                jobId,
                "INTERVIEW_PENDING",
                "msg-contract",
                "상품 이름을 알려주세요.",
                JobStatus.WAITING_USER_INTERVIEW,
                "상품 이름을 알려주세요.",
                Map.of(
                        "currentQuestion", "상품 이름을 알려주세요.",
                        "conversationMode", "slot_collection",
                        "questionType", "phase1_product",
                        "targetSlots", java.util.List.of("product_name"),
                        "pendingConfirmation", Map.of("slot", "product_name"),
                        "decisionCards", java.util.List.of(Map.of("slot", "product_name", "priority", "high")),
                        "openDecisions", java.util.List.of("product_name", "core_message"),
                        "interviewTurnIndex", 2,
                        "approvedBrief", false
                )
        );
        verify(sseSessionRegistry).broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && logEvent.getStateSnapshot() != null
                        && "slot_collection".equals(logEvent.getStateSnapshot().get("conversationMode"))
                        && "phase1_product".equals(logEvent.getStateSnapshot().get("questionType"))
                        && java.util.List.of("product_name").equals(logEvent.getStateSnapshot().get("targetSlots"))
                        && Boolean.FALSE.equals(logEvent.getStateSnapshot().get("approvedBrief"))
        ));
    }

    @Test
    @DisplayName("camelCase payload 키도 상태 메시지 계약으로 허용한다")
    void consumeStatusMessage_shouldAcceptCamelCasePayloadKeys() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("jobId", jobId.toString());
        payload.put("messageId", "msg-camel");
        payload.put("stateVersion", 2L);
        payload.put("runId", "run-123");
        payload.put("nodeName", "analyzer");
        payload.put("eventType", "STATE_UPDATED");
        payload.put("summary", "analysis merged");
        payload.put("stage", "ANALYZING");
        payload.put("message", "분석 결과 병합");
        payload.put("skeleton_url", "https://cdn/skeleton.json");
        payload.put("stateSnapshot", Map.of(
                "currentStage", "ANALYZING",
                "stateVersion", 2L
        ));

        given(agentService.shouldProcessStatusMessage(jobId, "ANALYZING")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, 2L)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, 2L, "ANALYZING")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, "msg-camel")).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).updateJobResult(jobId, JobStatus.ANALYZING, null, "https://cdn/skeleton.json", null, null);
        verify(agentWorkflowStateService).recordStatusEvent(
                jobId,
                "ANALYZING",
                "msg-camel",
                "분석 결과 병합",
                JobStatus.ANALYZING,
                null,
                Map.of(
                        "currentStage", "ANALYZING",
                        "stateVersion", 2L,
                        "skeletonUrl", "https://cdn/skeleton.json"
                )
        );
        verify(sseSessionRegistry).broadcastLog(eq(jobId), argThat(event ->
                event instanceof AgentJobLogEvent logEvent
                        && "run-123".equals(logEvent.getRunId())
                        && "analyzer".equals(logEvent.getNode())
                        && "STATE_UPDATED".equals(logEvent.getEventType())
                        && "analysis merged".equals(logEvent.getSummary())
                        && "https://cdn/skeleton.json".equals(logEvent.getSkeletonUrl())
                        && logEvent.getStateSnapshot() != null
                        && "ANALYZING".equals(logEvent.getStateSnapshot().get("currentStage"))
        ));
    }

    @Test
    @DisplayName("소싱 단계 메시지도 workflow state에 저장한다")
    void consumeStatusMessage_shouldRecordSourcingStageSnapshot() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "msg-source",
                "state_version", 0L,
                "stage", "SOURCING_DONE",
                "message", "소싱 완료",
                "state_snapshot", Map.of(
                        "sourceVideoUrl", "https://cdn/source.mp4",
                        "videoUrl", "https://youtube.com/watch?v=1"
                )
        );

        given(agentService.shouldProcessStatusMessage(jobId, "SOURCING_DONE")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, 0L)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, 0L, "SOURCING_DONE")).willReturn(false);
        given(agentWorkflowStateService.hasProcessedMessage(jobId, "msg-source")).willReturn(false);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentService).updateJobResult(jobId, JobStatus.SOURCING, null, null, null, null);
        verify(agentWorkflowStateService).recordStatusEvent(
                jobId,
                "SOURCING_DONE",
                "msg-source",
                "소싱 완료",
                JobStatus.SOURCING,
                null,
                Map.of(
                        "sourceVideoUrl", "https://cdn/source.mp4",
                        "videoUrl", "https://youtube.com/watch?v=1"
                )
        );
    }

    @Test
    @DisplayName("현재 command version보다 오래된 state_version의 상태 메시지는 무시한다")
    void consumeStatusMessage_shouldIgnoreStaleStateVersion() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "state_version", 1L,
                "stage", "ANALYZING",
                "message", "오래된 분석 로그",
                "skeletonUrl", "https://cdn/skeleton.json");

        given(agentService.shouldProcessStatusMessage(jobId, "ANALYZING")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, 1L)).willReturn(true);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentWorkflowStateService).isStaleStatusEvent(jobId, 1L);
        verifyNoInteractions(sseSessionRegistry);
        verify(agentService, org.mockito.Mockito.never())
                .updateJobResult(jobId, null, null, "https://cdn/skeleton.json", null, null);
    }

    @Test
    @DisplayName("같은 command 내에서 더 이른 stage가 늦게 오면 역순 메시지로 무시한다")
    void consumeStatusMessage_shouldIgnoreOutOfOrderStage() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "state_version", 0L,
                "stage", "ANALYZING",
                "message", "늦게 도착한 분석 로그"
        );

        given(agentService.shouldProcessStatusMessage(jobId, "ANALYZING")).willReturn(true);
        given(agentWorkflowStateService.isStaleStatusEvent(jobId, 0L)).willReturn(false);
        given(agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, 0L, "ANALYZING")).willReturn(true);

        agentStatusMessageListener.consumeStatusMessage(payload);

        verify(agentWorkflowStateService).isOutOfOrderStatusEvent(jobId, 0L, "ANALYZING");
        verifyNoInteractions(sseSessionRegistry);
        verify(agentService, org.mockito.Mockito.never())
                .updateJobResult(jobId, JobStatus.ANALYZING, null, null, null, null);
    }
}
