package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditAllocation;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;
import java.util.List;

import java.util.UUID;

public interface CreditAllocationRepository extends JpaRepository<CreditAllocation, UUID> {

    long countByUserId(UUID userId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT allocation FROM CreditAllocation allocation WHERE allocation.creditEventId = :eventId ORDER BY allocation.createdAt, allocation.allocationId")
    List<CreditAllocation> findByCreditEventIdForUpdate(@Param("eventId") UUID eventId);
}
