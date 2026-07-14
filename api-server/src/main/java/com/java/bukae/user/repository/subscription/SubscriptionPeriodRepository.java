package com.java.bukae.user.repository.subscription;

import com.java.bukae.user.entity.subscription.SubscriptionPeriod;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface SubscriptionPeriodRepository extends JpaRepository<SubscriptionPeriod, UUID> {
    List<SubscriptionPeriod> findBySubscriptionIdOrderByPeriodIndex(UUID subscriptionId);
    long countBySubscriptionId(UUID subscriptionId);
}
