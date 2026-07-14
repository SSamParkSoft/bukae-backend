package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.Subscription;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface SubscriptionRepository extends JpaRepository<Subscription, UUID> {
    boolean existsByUserIdAndStatusIn(UUID userId, Collection<SubscriptionStatus> statuses);
    Optional<Subscription> findTopByUserIdOrderByCreatedAtDesc(UUID userId);
}
