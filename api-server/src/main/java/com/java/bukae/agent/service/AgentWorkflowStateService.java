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

    private AgentWorkflowState getRequiredState(UUID jobId) {
        return agentWorkflowStateRepository.findById(jobId)
                .orElseThrow(() -> new IllegalStateException("Agent workflow state not found: " + jobId));
    }
}
