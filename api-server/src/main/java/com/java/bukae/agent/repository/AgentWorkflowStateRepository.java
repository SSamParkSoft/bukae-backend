package com.java.bukae.agent.repository;

import com.java.bukae.agent.entity.AgentWorkflowState;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AgentWorkflowStateRepository extends JpaRepository<AgentWorkflowState, UUID> {
}
