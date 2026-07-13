package com.java.bukae.user.repository.credit;

import com.java.bukae.user.entity.credit.CreditBucket;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface CreditBucketRepository extends JpaRepository<CreditBucket, UUID> {

    boolean existsByGrantKey(String grantKey);

    Optional<CreditBucket> findByGrantKey(String grantKey);

    long countByUserId(UUID userId);
}
