package com.java.bukae.agent.repository;

import com.java.bukae.agent.entity.AgentJob;
import com.java.bukae.agent.entity.JobStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.UUID;

/**
 * [AgentJob 레포지토리]
 * <p>
 * 비동기 에이전트 작업 내역 영속성을 관리합니다.
 * </p>
 */
@Repository
public interface AgentJobRepository extends JpaRepository<AgentJob, UUID> {

    // 특정 유저의 작업 내역 조회
    List<AgentJob> findAllByUserIdOrderByCreatedAtDesc(UUID userId);

    // 특정 유저의 특정 상태 작업 내역 조회
    List<AgentJob> findAllByUserIdAndStatusOrderByCreatedAtDesc(UUID userId, JobStatus status);
}
