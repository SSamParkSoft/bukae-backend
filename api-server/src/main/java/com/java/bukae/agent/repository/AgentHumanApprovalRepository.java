package com.java.bukae.agent.repository;

import com.java.bukae.agent.entity.AgentHumanApproval;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface AgentHumanApprovalRepository extends JpaRepository<AgentHumanApproval, Long> {

    Optional<AgentHumanApproval> findTopByJobIdAndStatusOrderByCreatedAtDesc(UUID jobId, String status);

    Optional<AgentHumanApproval> findTopByRunIdAndApprovalTypeAndStatusOrderByCreatedAtDesc(
            UUID runId,
            String approvalType,
            String status
    );
}
