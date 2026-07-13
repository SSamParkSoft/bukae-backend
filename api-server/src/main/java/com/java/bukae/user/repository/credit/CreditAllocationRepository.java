package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditAllocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CreditAllocationRepository extends JpaRepository<CreditAllocation, UUID> {

    long countByUserId(UUID userId);
}
