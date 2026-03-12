package com.java.bukae.agent.service;

import com.java.bukae.agent.entity.AgentHumanApproval;
import com.java.bukae.agent.repository.AgentHumanApprovalRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AgentHumanApprovalService {

    private final AgentHumanApprovalRepository agentHumanApprovalRepository;

    @Transactional
    public void recordRequiredApproval(UUID runId, UUID jobId, String approvalType, String reason) {
        if (runId == null || jobId == null || approvalType == null || approvalType.isBlank()) {
            return;
        }

        Optional<AgentHumanApproval> existing = agentHumanApprovalRepository
                .findTopByRunIdAndApprovalTypeAndStatusOrderByCreatedAtDesc(runId, approvalType, "PENDING");
        if (existing.isPresent()) {
            return;
        }

        agentHumanApprovalRepository.save(AgentHumanApproval.required(runId, jobId, approvalType, reason));
    }

    @Transactional(readOnly = true)
    public Optional<AgentHumanApproval> findLatestPendingByJobId(UUID jobId) {
        return agentHumanApprovalRepository.findTopByJobIdAndStatusOrderByCreatedAtDesc(jobId, "PENDING");
    }
}
