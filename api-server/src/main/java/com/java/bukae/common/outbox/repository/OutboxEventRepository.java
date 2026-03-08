package com.java.bukae.common.outbox.repository;

import com.java.bukae.common.outbox.entity.OutboxEvent;
import com.java.bukae.common.outbox.entity.OutboxStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface OutboxEventRepository extends JpaRepository<OutboxEvent, UUID> {

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT oe
            FROM OutboxEvent oe
            WHERE oe.status = :status
              AND oe.availableAt <= :now
            ORDER BY oe.createdAt ASC
            """)
    List<OutboxEvent> findPublishableEvents(
            @Param("status") OutboxStatus status,
            @Param("now") LocalDateTime now,
            Pageable pageable);
}
