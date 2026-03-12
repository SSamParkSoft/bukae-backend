package com.java.bukae.agent.repository;

import com.java.bukae.agent.entity.AgentRun;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface AgentRunRepository extends JpaRepository<AgentRun, UUID> {

    Optional<AgentRun> findTopByJobIdOrderByCreatedAtDesc(UUID jobId);

    List<AgentRun> findByStatusInAndLeaseUntilBefore(Collection<String> statuses, LocalDateTime leaseUntil);
}
