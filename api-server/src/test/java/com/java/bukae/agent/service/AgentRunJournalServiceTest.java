package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentNodeExecution;
import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.repository.AgentNodeExecutionRepository;
import com.java.bukae.agent.repository.AgentRunRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentRunJournalServiceTest {

    @Mock
    private AgentRunRepository agentRunRepository;

    @Mock
    private AgentNodeExecutionRepository agentNodeExecutionRepository;

    @InjectMocks
    private AgentRunJournalService agentRunJournalService;

    @Test
    @DisplayName("RUN_STARTED control event는 agent_runs에 run journal을 생성해야 한다")
    void recordControlEvent_shouldCreateAgentRun() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        given(agentRunRepository.findById(runId)).willReturn(Optional.empty());
        given(agentRunRepository.save(any(AgentRun.class))).willAnswer(invocation -> invocation.getArgument(0));

        agentRunJournalService.recordControlEvent(
                jobId,
                "RUN_STARTED",
                2L,
                5L,
                Map.of(
                        "run_id", runId.toString(),
                        "workflow_version", "v2",
                        "planning_mode", "delta",
                        "lease_ttl_seconds", 60,
                        "summary", "workflow running"
                )
        );

        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(agentRunRepository).save(captor.capture());
        AgentRun savedRun = captor.getValue();
        assertThat(savedRun.getRunId()).isEqualTo(runId);
        assertThat(savedRun.getJobId()).isEqualTo(jobId);
        assertThat(savedRun.getActiveCommandVersion()).isEqualTo(2L);
        assertThat(savedRun.getStateVersion()).isEqualTo(5L);
        assertThat(savedRun.getWorkflowVersion()).isEqualTo("v2");
        assertThat(savedRun.getPlanningMode()).isEqualTo("delta");
        assertThat(savedRun.getStatus()).isEqualTo("RUNNING");
        assertThat(savedRun.getLeaseUntil()).isNotNull();
    }

    @Test
    @DisplayName("NODE_STARTED와 NODE_COMPLETED는 agent_node_executions에 trace를 남겨야 한다")
    void recordControlEvent_shouldTrackNodeExecution() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun existingRun = AgentRun.initialize(runId, jobId);
        given(agentRunRepository.findById(runId)).willReturn(Optional.of(existingRun));
        given(agentRunRepository.save(any(AgentRun.class))).willAnswer(invocation -> invocation.getArgument(0));
        given(agentNodeExecutionRepository.findTopByRunIdAndCommandVersionAndNodeNameAndAttemptOrderByCreatedAtDesc(
                runId, 3L, "brief_reviewer", 1
        )).willReturn(Optional.empty(), Optional.of(
                AgentNodeExecution.start(runId, jobId, 3L, "brief_reviewer", 1, "gemini-2.5-flash", "brief-v1")
        ));

        agentRunJournalService.recordControlEvent(
                jobId,
                "NODE_STARTED",
                3L,
                6L,
                Map.of(
                        "run_id", runId.toString(),
                        "node_name", "brief_reviewer",
                        "attempt", 1,
                        "model_name", "gemini-2.5-flash",
                        "prompt_version", "brief-v1"
                )
        );

        agentRunJournalService.recordControlEvent(
                jobId,
                "NODE_COMPLETED",
                3L,
                6L,
                Map.of(
                        "run_id", runId.toString(),
                        "node_name", "brief_reviewer",
                        "attempt", 1,
                        "node_status", "completed",
                        "latency_ms", 210,
                        "model_name", "gemini-2.5-flash",
                        "prompt_version", "brief-v1"
                )
        );

        ArgumentCaptor<AgentNodeExecution> captor = ArgumentCaptor.forClass(AgentNodeExecution.class);
        verify(agentNodeExecutionRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        AgentNodeExecution completedExecution = captor.getAllValues().get(1);
        assertThat(completedExecution.getNodeName()).isEqualTo("brief_reviewer");
        assertThat(completedExecution.getStatus()).isEqualTo("completed");
        assertThat(completedExecution.getLatencyMs()).isEqualTo(210);
        assertThat(completedExecution.getEndedAt()).isNotNull();
    }

    @Test
    @DisplayName("유저 답변 재개 시 최신 run lease와 상태를 즉시 갱신해야 한다")
    void resumeLatestRun_shouldRefreshLeaseAndStatus() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun existingRun = AgentRun.builder()
                .runId(runId)
                .jobId(jobId)
                .status(AgentRun.STATUS_PAUSED_USER_INPUT)
                .activeCommandVersion(2L)
                .stateVersion(2L)
                .workflowVersion("v1")
                .build();
        given(agentRunRepository.findTopByJobIdOrderByCreatedAtDesc(jobId)).willReturn(Optional.of(existingRun));
        given(agentRunRepository.save(any(AgentRun.class))).willAnswer(invocation -> invocation.getArgument(0));

        agentRunJournalService.resumeLatestRun(jobId, 3L, 3L, "v2", 60);

        ArgumentCaptor<AgentRun> captor = ArgumentCaptor.forClass(AgentRun.class);
        verify(agentRunRepository).save(captor.capture());
        AgentRun savedRun = captor.getValue();
        assertThat(savedRun.getStatus()).isEqualTo("RUNNING");
        assertThat(savedRun.getActiveCommandVersion()).isEqualTo(3L);
        assertThat(savedRun.getStateVersion()).isEqualTo(3L);
        assertThat(savedRun.getWorkflowVersion()).isEqualTo("v2");
        assertThat(savedRun.getLastHeartbeatAt()).isNotNull();
        assertThat(savedRun.getLeaseUntil()).isNotNull();
    }

    @Test
    @DisplayName("stale run 조회는 pause 상태를 recovery 대상에서 제외해야 한다")
    void findStaleRuns_shouldExcludePausedUserInput() {
        agentRunJournalService.findStaleRuns(java.time.LocalDateTime.now());

        verify(agentRunRepository).findByStatusInAndLeaseUntilBefore(
                eq(java.util.List.of(AgentRun.STATUS_RUNNING, "REVIEWING", "GENERATING")),
                any(java.time.LocalDateTime.class)
        );
    }
}
