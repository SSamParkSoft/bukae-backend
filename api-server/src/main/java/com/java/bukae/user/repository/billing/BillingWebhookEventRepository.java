package com.java.bukae.user.repository.billing;

import com.java.bukae.user.entity.billing.BillingWebhookEvent;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface BillingWebhookEventRepository extends JpaRepository<BillingWebhookEvent, UUID> {

    Optional<BillingWebhookEvent> findByDeduplicationKey(String deduplicationKey);

    boolean existsByDeduplicationKey(String deduplicationKey);

    Optional<BillingWebhookEvent> findByProviderOrderId(String providerOrderId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT event FROM BillingWebhookEvent event WHERE event.deduplicationKey = :key")
    Optional<BillingWebhookEvent> findByDeduplicationKeyForUpdate(@Param("key") String deduplicationKey);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT event FROM BillingWebhookEvent event WHERE event.billingWebhookEventId = :id")
    Optional<BillingWebhookEvent> findByIdForUpdate(@Param("id") UUID eventId);

    @Query(value = "SELECT pg_advisory_xact_lock(hashtextextended(CAST(:key AS text), 939))", nativeQuery = true)
    void lockDeduplicationKey(@Param("key") String deduplicationKey);

    java.util.List<BillingWebhookEvent> findTop50ByProcessingStatusOrderByReceivedAtAsc(String processingStatus);
}
