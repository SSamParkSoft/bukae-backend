package com.java.bukae.observability.repository;

import com.java.bukae.observability.entity.AiObservabilityEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface AiObservabilityEventRepository extends JpaRepository<AiObservabilityEvent, UUID> {
    boolean existsByIdempotencyKey(String idempotencyKey);

    Optional<AiObservabilityEvent> findByIdempotencyKey(String idempotencyKey);

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from AiObservabilityEvent event where event.occurredAt < :cutoff")
    int deleteAllOccurredBefore(LocalDateTime cutoff);
}
