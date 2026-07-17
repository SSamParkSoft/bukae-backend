package com.java.bukae.user.repository.account;

import com.java.bukae.user.entity.account.AccountWithdrawalCleanup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccountWithdrawalCleanupRepository extends JpaRepository<AccountWithdrawalCleanup, UUID> {

    Optional<AccountWithdrawalCleanup> findByUserId(UUID userId);
}
