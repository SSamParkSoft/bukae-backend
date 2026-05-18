package com.java.bukae.observability.repository;

import com.java.bukae.observability.entity.ProductEvent;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;

import java.time.LocalDateTime;
import java.util.UUID;

public interface ProductEventRepository extends JpaRepository<ProductEvent, UUID> {

    @Modifying(clearAutomatically = true, flushAutomatically = true)
    @Query("delete from ProductEvent event where event.occurredAt < :cutoff")
    int deleteAllOccurredBefore(LocalDateTime cutoff);
}
