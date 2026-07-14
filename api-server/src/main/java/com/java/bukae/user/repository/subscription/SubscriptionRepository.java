package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    boolean existsByUserIdAndStatusIn(UUID userId, Collection<SubscriptionStatus> statuses);
    Optional<Subscription> findTopByUserIdOrderByCreatedAtDesc(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT subscription FROM Subscription subscription WHERE subscription.subscriptionId = :subscriptionId")
    Optional<Subscription> findByIdForUpdate(@Param("subscriptionId") UUID subscriptionId);
}
