package com.java.bukae.observability.repository;

import com.java.bukae.observability.entity.AuditEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.UUID;

public interface AuditEventRepository extends JpaRepository<AuditEvent, UUID> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from AuditEvent event where event.occurredAt < :cutoff")
    int deleteAllOccurredBefore(LocalDateTime cutoff);
}
