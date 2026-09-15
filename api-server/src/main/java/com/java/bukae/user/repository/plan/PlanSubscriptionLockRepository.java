package com.java.bukae.user.repository.plan;

import com.java.bukae.user.entity.subscription.Subscription;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface PlanSubscriptionLockRepository extends JpaRepository<Subscription, UUID> {
    @Query(value = """
            select * from subscriptions
            where user_id = :userId
            order by created_at desc, subscription_id desc
            limit 1
            for update
            """, nativeQuery = true)
    Optional<Subscription> findLatestByUserIdForUpdate(@Param("userId") UUID userId);
}
