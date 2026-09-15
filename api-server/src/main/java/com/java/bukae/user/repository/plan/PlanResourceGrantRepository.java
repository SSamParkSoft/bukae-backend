package com.java.bukae.user.repository.plan;

import com.java.bukae.user.entity.plan.PlanResourceGrant;
import com.java.bukae.user.entity.plan.PlanResourceType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface PlanResourceGrantRepository extends JpaRepository<PlanResourceGrant, UUID> {
    boolean existsByUserIdAndResourceTypeAndResourceId(UUID userId, PlanResourceType resourceType, UUID resourceId);

    Optional<PlanResourceGrant> findByUserIdAndResourceTypeAndResourceId(
            UUID userId, PlanResourceType resourceType, UUID resourceId);
}
