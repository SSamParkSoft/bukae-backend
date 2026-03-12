package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentWorkflowStateRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AgentWorkflowStateServiceTest {

    @Mock
    private AgentWorkflowStateRepository agentWorkflowStateRepository;

    @Mock
    private AgentRunJournalService agentRunJournalService;

    @InjectMocks
    private AgentWorkflowStateService agentWorkflowStateService;

    @Test
    @DisplayName("job 생성 시 초기 workflow state를 저장해야 한다")
    void initializeForJob_shouldCreateInitialState() {
        UUID jobId = UUID.randomUUID();
        AgentJob job = AgentJob.builder()
                .id(jobId)
                .userId(UUID.randomUUID())
                .status(JobStatus.PENDING)
                .videoUrl("https://video")
                .productInfoText("상품 설명")
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.empty());

        agentWorkflowStateService.initializeForJob(job);

        verify(agentWorkflowStateRepository).save(any(AgentWorkflowState.class));
    }

    @Test
    @DisplayName("status event는 state version과 snapshot을 갱신해야 한다")
    void recordStatusEvent_shouldAdvanceVersionAndMergeSnapshot() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .snapshotData(Map.of("videoUrl", "https://video"))
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        agentWorkflowStateService.recordStatusEvent(
                jobId,
                "COMPLETED",
                "msg-1",
                "완료",
                JobStatus.COMPLETED,
                null,
                Map.of(
                        "guideUrl", "https://cdn/guide.json",
                        "scriptUrl", "https://cdn/script.md"
                )
        );

        assertThat(state.getStateVersion()).isEqualTo(1L);
        assertThat(state.getJobStatus()).isEqualTo(JobStatus.COMPLETED);
        assertThat(state.getSnapshotData())
                .containsEntry("stateVersion", 1L)
                .containsEntry("workflowVersion", "v1")
                .containsEntry("currentStage", "COMPLETED")
                .containsEntry("jobStatus", "COMPLETED")
                .containsEntry("guideUrl", "https://cdn/guide.json")
                .containsEntry("scriptUrl", "https://cdn/script.md");
    }

    @Test
    @DisplayName("같은 message_id를 이미 처리한 workflow state는 중복으로 판단해야 한다")
    void hasProcessedMessage_shouldReturnTrue_whenMessageIdMatches() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .lastMessageId("msg-1")
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        boolean processed = agentWorkflowStateService.hasProcessedMessage(jobId, "msg-1");

        assertThat(processed).isTrue();
    }

    @Test
    @DisplayName("직전 메시지가 아니어도 최근에 처리한 message_id는 중복으로 판단해야 한다")
    void hasProcessedMessage_shouldReturnTrue_whenMessageIdExistsInRecentHistory() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .lastMessageId("msg-3")
                .recentMessageIds(java.util.List.of("msg-1", "msg-2", "msg-3"))
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        boolean processed = agentWorkflowStateService.hasProcessedMessage(jobId, "msg-1");

        assertThat(processed).isTrue();
    }

    @Test
    @DisplayName("현재 active command version보다 작은 state_version은 오래된 상태 메시지로 판단해야 한다")
    void isStaleStatusEvent_shouldReturnTrue_whenIncomingVersionIsOlderThanActiveCommandVersion() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .activeCommandVersion(3L)
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        boolean stale = agentWorkflowStateService.isStaleStatusEvent(jobId, 2L);

        assertThat(stale).isTrue();
    }

    @Test
    @DisplayName("같은 active command 내에서 더 이른 stage가 늦게 오면 역순 이벤트로 판단해야 한다")
    void isOutOfOrderStatusEvent_shouldReturnTrue_whenStageOrderMovesBackward() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.WAITING_USER_INTERVIEW)
                .currentStage("INTERVIEW_PENDING")
                .activeCommandVersion(0L)
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        boolean outOfOrder = agentWorkflowStateService.isOutOfOrderStatusEvent(jobId, 0L, "ANALYZING");

        assertThat(outOfOrder).isTrue();
    }

    @Test
    @DisplayName("control event는 active command version과 run metadata를 갱신해야 한다")
    void recordControlEvent_shouldMergeControlMetadata() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("ANALYZING")
                .snapshotData(Map.of("videoUrl", "https://video"))
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        agentWorkflowStateService.recordControlEvent(
                jobId,
                "CHECKPOINT",
                "control-1",
                4L,
                7L,
                "v2",
                "shot_strategist",
                Map.of("lastCheckpointStage", "shot_strategist"),
                Map.of("run_id", "run-123", "last_checkpoint_stage", "shot_strategist")
        );

        assertThat(state.getActiveCommandVersion()).isEqualTo(4L);
        assertThat(state.getWorkflowVersion()).isEqualTo("v2");
        assertThat(state.getCurrentStage()).isEqualTo("shot_strategist");
        assertThat(state.getSnapshotData()).containsEntry("lastCheckpointStage", "shot_strategist");
        assertThat((Map<String, Object>) state.getSnapshotData().get("runMetadata"))
                .containsEntry("run_id", "run-123")
                .containsEntry("last_checkpoint_stage", "shot_strategist");
        verify(agentRunJournalService).recordControlEvent(
                jobId,
                "CHECKPOINT",
                4L,
                7L,
                Map.of("run_id", "run-123", "last_checkpoint_stage", "shot_strategist")
        );
    }

    @Test
    @DisplayName("recovery resume 준비는 command version을 증가시키고 snapshot에 recovery metadata를 남겨야 한다")
    void prepareRecoveryResume_shouldIncreaseCommandVersion() {
        UUID jobId = UUID.randomUUID();
        AgentWorkflowState state = AgentWorkflowState.builder()
                .jobId(jobId)
                .jobStatus(JobStatus.ANALYZING)
                .currentStage("generator")
                .stateVersion(5L)
                .activeCommandVersion(3L)
                .workflowVersion("v2")
                .snapshotData(Map.of("runMetadata", Map.of("run_id", UUID.randomUUID().toString())))
                .build();

        given(agentWorkflowStateRepository.findById(jobId)).willReturn(Optional.of(state));

        AgentWorkflowStateService.RecoveryResumeCommand command =
                agentWorkflowStateService.prepareRecoveryResume(jobId, 2);

        assertThat(command.commandVersion()).isEqualTo(4L);
        assertThat(command.stateVersion()).isEqualTo(5L);
        assertThat(command.workflowVersion()).isEqualTo("v2");
        assertThat(command.stateSnapshot())
                .containsEntry("activeCommandVersion", 4L)
                .containsEntry("recoveryAttempts", 2);
        assertThat((Map<String, Object>) command.stateSnapshot().get("runMetadata"))
                .containsEntry("command_version", 4L)
                .containsEntry("recovery_attempts", 2);
    }
}
