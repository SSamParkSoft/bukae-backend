package com.java.bukae.user.repository.account;

import com.java.bukae.user.entity.account.AccountIdentityTombstone;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;
import java.util.UUID;

@Repository
public interface AccountIdentityTombstoneRepository extends JpaRepository<AccountIdentityTombstone, UUID> {

    Optional<AccountIdentityTombstone> findByProviderAndProviderSubjectHash(
            String provider,
            String providerSubjectHash);
}
