package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.AgentWorkflowState;
import com.java.bukae.agent.entity.JobStatus;
import com.java.bukae.agent.repository.AgentWorkflowStateRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AgentWorkflowStateService {

    private final AgentWorkflowStateRepository agentWorkflowStateRepository;
    private final AgentRunJournalService agentRunJournalService;

    @Transactional
    public void initializeForJob(AgentJob job) {
        agentWorkflowStateRepository.findById(job.getId())
                .orElseGet(() -> agentWorkflowStateRepository.save(AgentWorkflowState.initialize(job)));
    }

    @Transactional
    public void recordInterviewAnswer(UUID jobId, String answer) {
        AgentWorkflowState state = getRequiredState(jobId);
        state.recordInterviewAnswer(answer);
    }

    @Transactional
    public void recordStatusEvent(
            UUID jobId,
            String stage,
            String messageId,
            String message,
            JobStatus nextJobStatus,
            String currentQuestion,
            Map<String, Object> stateSnapshot
    ) {
        AgentWorkflowState state = getRequiredState(jobId);
        Map<String, Object> snapshotPatch = new HashMap<>();
        if (stateSnapshot != null && !stateSnapshot.isEmpty()) {
            snapshotPatch.putAll(stateSnapshot);
        }
        state.recordStatusEvent(stage, messageId, message, nextJobStatus, currentQuestion, snapshotPatch);
    }

    @Transactional
    public void recordFailure(UUID jobId, String eventType, String errorMessage) {
        AgentWorkflowState state = getRequiredState(jobId);
        state.recordFailure(eventType, errorMessage);
    }

    @Transactional
    public void recordControlEvent(
            UUID jobId,
            String eventType,
            String messageId,
            Long commandVersion,
            Long stateVersion,
            String workflowVersion,
            String currentStage,
            Map<String, Object> snapshotPatch,
            Map<String, Object> runMetadataPatch
    ) {
        AgentWorkflowState state = getRequiredState(jobId);
        if (runMetadataPatch != null && !runMetadataPatch.isEmpty()) {
            state.mergeRunMetadata(runMetadataPatch);
        }
        state.recordControlEvent(
                eventType,
                messageId,
                commandVersion,
                stateVersion,
                workflowVersion,
                currentStage,
                snapshotPatch
        );
        agentRunJournalService.recordControlEvent(
                jobId,
                eventType,
                commandVersion,
                stateVersion,
                runMetadataPatch
        );
    }

    @Transactional(readOnly = true)
    public Optional<AgentWorkflowState> findByJobId(UUID jobId) {
        return agentWorkflowStateRepository.findById(jobId);
    }

    @Transactional(readOnly = true)
    public AgentWorkflowState getByJobId(UUID jobId) {
        return getRequiredState(jobId);
    }

    @Transactional(readOnly = true)
    public boolean hasProcessedMessage(UUID jobId, String messageId) {
        if (messageId == null || messageId.isBlank()) {
            return false;
        }

        return agentWorkflowStateRepository.findById(jobId)
                .map(state -> state.hasProcessedMessage(messageId))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean isStaleStatusEvent(UUID jobId, Long incomingStateVersion) {
        if (incomingStateVersion == null) {
            return false;
        }

        return agentWorkflowStateRepository.findById(jobId)
                .map(state -> state.isStaleStatusEvent(incomingStateVersion))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean isOutOfOrderStatusEvent(UUID jobId, Long incomingStateVersion, String incomingStage) {
        if (incomingStateVersion == null || incomingStage == null) {
            return false;
        }

        return agentWorkflowStateRepository.findById(jobId)
                .map(state -> state.isOutOfOrderStage(incomingStateVersion, incomingStage))
                .orElse(false);
    }

    @Transactional(readOnly = true)
    public boolean isStaleCommandEvent(UUID jobId, Long incomingCommandVersion) {
        if (incomingCommandVersion == null) {
            return false;
        }

        return agentWorkflowStateRepository.findById(jobId)
                .map(state -> incomingCommandVersion < state.getActiveCommandVersion())
                .orElse(false);
    }

    @Transactional
    public RecoveryResumeCommand prepareRecoveryResume(UUID jobId, int recoveryAttempts) {
        AgentWorkflowState state = getRequiredState(jobId);
        state.prepareRecoveryCommand(recoveryAttempts);

        Map<String, Object> snapshot = state.getSnapshotData() == null
                ? new HashMap<>()
                : new HashMap<>(state.getSnapshotData());

        return new RecoveryResumeCommand(
                state.getJobId(),
                state.getStateVersion(),
                state.getActiveCommandVersion(),
                state.getWorkflowVersion(),
                snapshot
        );
    }

    public record RecoveryResumeCommand(
            UUID jobId,
            long stateVersion,
            long commandVersion,
            String workflowVersion,
            Map<String, Object> stateSnapshot
    ) {
    }

    private AgentWorkflowState getRequiredState(UUID jobId) {
        return agentWorkflowStateRepository.findById(jobId)
                .orElseThrow(() -> new IllegalStateException("Agent workflow state not found: " + jobId));
    }
}
