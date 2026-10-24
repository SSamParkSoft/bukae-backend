package com.java.bukae.user.repository.auth;

import com.java.bukae.user.entity.auth.McpConnection;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface McpConnectionRepository extends JpaRepository<McpConnection, UUID> {
    Optional<McpConnection> findByAuthorizationId(String authorizationId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select c from McpConnection c where c.id=:id")
    Optional<McpConnection> findByIdForUpdate(@Param("id") UUID id);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query(
            "select c from McpConnection c where c.userId=:userId and"
                    + " c.registeredClientId=:clientId")
    Optional<McpConnection> findPairForUpdate(
            @Param("userId") UUID userId, @Param("clientId") String clientId);

    List<McpConnection> findByUserIdAndStatus(UUID userId, String status);
}
