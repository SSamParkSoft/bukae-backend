package com.java.bukae.project.repository;

import com.java.bukae.project.entity.IntakeSubmission;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface IntakeSubmissionRepository extends JpaRepository<IntakeSubmission, UUID> {

    Optional<IntakeSubmission> findTopByProjectIdOrderByVersionNoDesc(UUID projectId);
}
