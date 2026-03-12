package com.java.bukae.agent.repository;

import com.java.bukae.agent.entity.AgentNodeExecution;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentNodeExecutionRepository extends JpaRepository<AgentNodeExecution, Long> {

    Optional<AgentNodeExecution> findTopByRunIdAndCommandVersionAndNodeNameAndAttemptOrderByCreatedAtDesc(
            UUID runId,
            long commandVersion,
            String nodeName,
            int attempt
    );

    Optional<AgentNodeExecution> findTopByRunIdOrderByCreatedAtDesc(UUID runId);

    Optional<AgentNodeExecution> findTopByRunIdAndStatusOrderByCreatedAtDesc(UUID runId, String status);

    List<AgentNodeExecution> findByRunId(UUID runId);
}
