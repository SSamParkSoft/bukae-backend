package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ProjectRuntimeCallbackReceipt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface ProjectRuntimeCallbackReceiptRepository extends JpaRepository<ProjectRuntimeCallbackReceipt, UUID> {

    boolean existsByIdempotencyKey(String idempotencyKey);
}
