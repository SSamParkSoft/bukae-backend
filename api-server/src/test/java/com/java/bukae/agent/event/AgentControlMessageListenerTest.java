package com.java.bukae.agent.event;

import com.java.bukae.agent.service.AgentWorkflowStateService;
import com.java.bukae.agent.service.AgentHumanApprovalService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;

@ExtendWith(MockitoExtension.class)
class AgentControlMessageListenerTest {

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

    @Mock
    private AgentHumanApprovalService agentHumanApprovalService;

    @InjectMocks
    private AgentControlMessageListener agentControlMessageListener;

    @Test
    @DisplayName("checkpoint control 메시지는 workflow state snapshot과 run metadata를 갱신해야 한다")
    void consumeControlMessage_shouldRecordCheckpoint() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("job_id", jobId.toString());
        payload.put("message_id", "control-1");
        payload.put("event_type", "CHECKPOINT");
        payload.put("run_id", "run-123");
        payload.put("command_version", 4L);
        payload.put("state_version", 7L);
        payload.put("workflow_version", "v2");
        payload.put("last_checkpoint_stage", "shot_strategist");
        payload.put("planning_mode", "delta");
        payload.put("summary", "shot_strategist checkpoint");
        payload.put("state_snapshot", Map.of(
                "currentQuestion", "질문",
                "filledSlots", Map.of("core_message", "핵심")
        ));

        given(agentWorkflowStateService.hasProcessedMessage(jobId, "control-1")).willReturn(false);
        given(agentWorkflowStateService.isStaleCommandEvent(jobId, 4L)).willReturn(false);

        agentControlMessageListener.consumeControlMessage(payload);

        verify(agentWorkflowStateService).recordControlEvent(
                eq(jobId),
                eq("CHECKPOINT"),
                eq("control-1"),
                eq(4L),
                eq(7L),
                eq("v2"),
                eq("shot_strategist"),
                anyMap(),
                anyMap()
        );
    }

    @Test
    @DisplayName("이미 처리한 control 메시지는 무시한다")
    void consumeControlMessage_shouldIgnoreDuplicateMessage() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "control-dup",
                "event_type", "HEARTBEAT",
                "command_version", 2L
        );

        given(agentWorkflowStateService.hasProcessedMessage(jobId, "control-dup")).willReturn(true);

        agentControlMessageListener.consumeControlMessage(payload);

        verify(agentWorkflowStateService).hasProcessedMessage(jobId, "control-dup");
        verifyNoMoreInteractions(agentWorkflowStateService);
    }

    @Test
    @DisplayName("오래된 command version의 control 메시지는 무시한다")
    void consumeControlMessage_shouldIgnoreStaleCommand() {
        UUID jobId = UUID.randomUUID();
        Map<String, Object> payload = Map.of(
                "job_id", jobId.toString(),
                "message_id", "control-stale",
                "event_type", "NODE_COMPLETED",
                "command_version", 1L
        );

        given(agentWorkflowStateService.hasProcessedMessage(jobId, "control-stale")).willReturn(false);
        given(agentWorkflowStateService.isStaleCommandEvent(jobId, 1L)).willReturn(true);

        agentControlMessageListener.consumeControlMessage(payload);

        verify(agentWorkflowStateService).hasProcessedMessage(jobId, "control-stale");
        verify(agentWorkflowStateService).isStaleCommandEvent(jobId, 1L);
        verifyNoMoreInteractions(agentWorkflowStateService);
    }

    @Test
    @DisplayName("human approval control 메시지는 approval journal에도 기록해야 한다")
    void consumeControlMessage_shouldRecordHumanApproval() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        Map<String, Object> payload = new java.util.HashMap<>();
        payload.put("job_id", jobId.toString());
        payload.put("run_id", runId.toString());
        payload.put("message_id", "control-approval");
        payload.put("event_type", "HUMAN_APPROVAL_REQUIRED");
        payload.put("command_version", 3L);
        payload.put("node_name", "claim_safety");
        payload.put("summary", "public figure approval required");

        given(agentWorkflowStateService.hasProcessedMessage(jobId, "control-approval")).willReturn(false);
        given(agentWorkflowStateService.isStaleCommandEvent(jobId, 3L)).willReturn(false);

        agentControlMessageListener.consumeControlMessage(payload);

        verify(agentHumanApprovalService).recordRequiredApproval(
                runId,
                jobId,
                "claim_safety",
                "public figure approval required"
        );
    }
}
