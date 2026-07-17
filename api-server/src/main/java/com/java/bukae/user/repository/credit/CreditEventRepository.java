package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.Optional;
import java.time.LocalDateTime;

import java.util.UUID;

public interface CreditEventRepository extends JpaRepository<CreditEvent, UUID> {
    interface SettlementContext {
        UUID getEventId();
        UUID getUserId();
        LocalDateTime getReservedAt();
    }

    @Query(value = "select pg_advisory_xact_lock(hashtextextended(:idempotencyKey, 0))::text", nativeQuery = true)
    String lockIdempotencyKey(@Param("idempotencyKey") String idempotencyKey);

    boolean existsByIdempotencyKey(String idempotencyKey);

    Optional<CreditEvent> findByIdempotencyKey(String idempotencyKey);

    Optional<CreditEvent> findByReferenceIdAndEventType(UUID referenceId, CreditEventType eventType);

    @Query("SELECT event.eventId FROM CreditEvent event WHERE event.referenceId = :referenceId AND event.eventType = :eventType")
    Optional<UUID> findEventIdByReference(@Param("referenceId") UUID referenceId, @Param("eventType") CreditEventType eventType);

    @Query("SELECT event.userId FROM CreditEvent event WHERE event.eventId = :eventId")
    Optional<UUID> findUserIdByEventId(@Param("eventId") UUID eventId);

    @Query("SELECT event.requestedAmount FROM CreditEvent event WHERE event.eventId = :eventId")
    Optional<Long> findRequestedAmountByEventId(@Param("eventId") UUID eventId);

    @Query(value = """
            SELECT event_id AS "eventId", user_id AS "userId", created_at AS "reservedAt"
            FROM credit_events
            WHERE event_id = :eventId AND event_type = 'RESERVATION'
            """, nativeQuery = true)
    Optional<SettlementContext> findSettlementContext(@Param("eventId") UUID eventId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT event FROM CreditEvent event WHERE event.eventId = :eventId")
    Optional<CreditEvent> findByIdForUpdate(@Param("eventId") UUID eventId);

    long countByUserIdAndEventType(UUID userId, CreditEventType eventType);

    @Query(value = """
            SELECT EXISTS (
                SELECT 1
                FROM credit_events
                WHERE user_id = :userId
                  AND event_type = 'RESERVATION'
                  AND status IN ('RESERVED', 'PARTIALLY_SETTLED')
            )
            """, nativeQuery = true)
    boolean existsReservationInProgressByUserId(@Param("userId") UUID userId);
}
