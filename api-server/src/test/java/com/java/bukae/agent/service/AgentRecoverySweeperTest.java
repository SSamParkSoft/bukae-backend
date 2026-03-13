package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentRun;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.event.AgentInterviewAnswerSubmittedEvent;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentRecoverySweeperTest {

    @Mock
    private AgentRunJournalService agentRunJournalService;

    @Mock
    private AgentWorkflowStateService agentWorkflowStateService;

    @Mock
    private AgentService agentService;

    @Mock
    private ApplicationEventPublisher eventPublisher;

    @InjectMocks
    private AgentRecoverySweeper agentRecoverySweeper;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(agentRecoverySweeper, "leaseTtlSeconds", 60);
        ReflectionTestUtils.setField(agentRecoverySweeper, "maxRecoveryAttempts", 3);
        ReflectionTestUtils.setField(agentRecoverySweeper, "minStateAgeSeconds", 15);
    }

    @Test
    @DisplayName("interview pending run은 pause 상태를 유지하고 자동 recovery를 발행하지 않는다")
    void sweepStaleRuns_shouldSkipInterviewPending() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun staleRun = AgentRun.initialize(runId, jobId);
        staleRun.applyControlEvent("HUMAN_APPROVAL_REQUIRED", 2L, 5L, "v1", null, null, null, null, 60, null);
        AgentWorkflowState workflowState = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.WAITING_USER_INTERVIEW)
                .currentStage("INTERVIEW_PENDING")
                .interviewPending(true)
                .build();

        given(agentRunJournalService.findStaleRuns(org.mockito.ArgumentMatchers.any(LocalDateTime.class)))
                .willReturn(List.of(staleRun));
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(workflowState);

        agentRecoverySweeper.sweepStaleRuns();

        assertThat(staleRun.getStatus()).isEqualTo(AgentRun.STATUS_PAUSED_USER_INPUT);
        verify(agentRunJournalService).deferLease(runId, 60);
        verify(eventPublisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("최근 상태 변경이 있으면 recovery를 보류하고 lease만 연장한다")
    void sweepStaleRuns_shouldDeferWhenStateWasUpdatedRecently() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun staleRun = AgentRun.initialize(runId, jobId);
        AgentWorkflowState workflowState = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .build();
        ReflectionTestUtils.setField(workflowState, "updatedAt", LocalDateTime.now());

        given(agentRunJournalService.findStaleRuns(org.mockito.ArgumentMatchers.any(LocalDateTime.class)))
                .willReturn(List.of(staleRun));
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(workflowState);

        agentRecoverySweeper.sweepStaleRuns();

        verify(agentRunJournalService).deferLease(runId, 60);
        verify(eventPublisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }

    @Test
    @DisplayName("stale run은 command version을 올린 recovery resume event를 발행해야 한다")
    void sweepStaleRuns_shouldPublishRecoveryEvent() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun staleRun = AgentRun.initialize(runId, jobId);
        AgentWorkflowState workflowState = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("generator")
                .build();
        AgentWorkflowStateService.RecoveryResumeCommand recoveryResume =
                new AgentWorkflowStateService.RecoveryResumeCommand(
                        jobId,
                        5L,
                        4L,
                        "v2",
                        Map.of("activeCommandVersion", 4L)
                );

        given(agentRunJournalService.findStaleRuns(org.mockito.ArgumentMatchers.any(LocalDateTime.class)))
                .willReturn(List.of(staleRun));
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(workflowState);
        given(agentWorkflowStateService.prepareRecoveryResume(jobId, 1)).willReturn(recoveryResume);

        agentRecoverySweeper.sweepStaleRuns();

        verify(agentRunJournalService).markRecoveryRequested(runId, 4L, 60);
        ArgumentCaptor<AgentInterviewAnswerSubmittedEvent> captor =
                ArgumentCaptor.forClass(AgentInterviewAnswerSubmittedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().jobId()).isEqualTo(jobId);
        assertThat(captor.getValue().commandVersion()).isEqualTo(4L);
        assertThat(captor.getValue().triggerType()).isEqualTo("recovery");
        assertThat(captor.getValue().answer()).isNull();
    }

    @Test
    @DisplayName("recovery 시도가 최대치를 넘으면 run과 job을 FAILED 처리한다")
    void sweepStaleRuns_shouldFailWhenRecoveryAttemptsExhausted() {
        UUID jobId = UUID.randomUUID();
        UUID runId = UUID.randomUUID();
        AgentRun staleRun = AgentRun.builder()
                .runId(runId)
                .jobId(jobId)
                .status("RUNNING")
                .recoveryAttempts(3)
                .build();
        AgentWorkflowState workflowState = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("generator")
                .build();

        given(agentRunJournalService.findStaleRuns(org.mockito.ArgumentMatchers.any(LocalDateTime.class)))
                .willReturn(List.of(staleRun));
        given(agentWorkflowStateService.getByJobId(jobId)).willReturn(workflowState);

        agentRecoverySweeper.sweepStaleRuns();

        verify(agentRunJournalService).markRecoveryExhausted(runId);
        verify(agentService).markJobFailedFromDlq(jobId, "Worker recovery attempts exhausted");
        verify(eventPublisher, never()).publishEvent(org.mockito.ArgumentMatchers.any());
    }
}
