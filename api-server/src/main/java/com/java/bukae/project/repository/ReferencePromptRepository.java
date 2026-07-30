package com.java.bukae.project.repository;

import com.java.bukae.project.entity.ReferencePrompt;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface ReferencePromptRepository extends JpaRepository<ReferencePrompt, UUID> {
    Optional<ReferencePrompt> findByPromptIdAndUserId(UUID promptId, UUID userId);

    Optional<ReferencePrompt> findByUserIdAndIdempotencyKey(UUID userId, String idempotencyKey);
}
