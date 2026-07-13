package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditEvent;
import com.java.bukae.user.entity.credit.CreditEventType;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CreditEventRepository extends JpaRepository<CreditEvent, UUID> {

    boolean existsByIdempotencyKey(String idempotencyKey);

    long countByUserIdAndEventType(UUID userId, CreditEventType eventType);
}
