package com.java.bukae.user.service.auth;

import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.auth.McpConnection;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.McpConnectionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

/** 사용자 연결의 생명주기/소유권 경계. OAuth protocol과 credential 저장은 security/mcp가 담당한다. */
public final class McpConnectionService {
    private final McpConnectionRepository connections;
    private final UserRepository users;
    private final AccountLifecycleFence lifecycle;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public McpConnectionService(
            McpConnectionRepository connections,
            UserRepository users,
            AccountLifecycleFence lifecycle,
            JdbcTemplate jdbc,
            PlatformTransactionManager manager) {
        this.connections = connections;
        this.users = users;
        this.lifecycle = lifecycle;
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
    }

    public McpConnection activate(UUID userId, String clientId, String family, Set<String> scopes) {
        return transaction.execute(
                status -> {
                    lifecycle.lockActive(userId);
                    var connection = connections.findPairForUpdate(userId, clientId).orElse(null);
                    Instant now = Instant.now();
                    if (connection == null)
                        connection = McpConnection.create(userId, clientId, family, scopes, now);
                    else {
                        // Replaced families have no usable credentials, even if their JWTs have TTL left.
                        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp where id=?",
                                connection.getAuthorizationId());
                        connection.activate(family, scopes, now);
                    }
                    return connections.saveAndFlush(connection);
                });
    }

    /** Cleanup, pending consent and issuance share the account fence before pair/grant locks. */
    public McpConnection lockPair(UUID userId, String clientId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Connection pair lock requires transaction");
        lifecycle.lock(userId);
        return connections.findPairForUpdate(userId, clientId).orElse(null);
    }

    public void renewLocked(McpConnection connection, String family, Instant deadline) {
        connection.renew(family, deadline, Instant.now());
        connections.saveAndFlush(connection);
    }

    public McpConnection findConnection(UUID id) {
        return connections.findById(id).orElseThrow();
    }

    /** 호출자 transaction 전체에서 lock을 유지한다. 소유권은 scalar로 읽어 JPA stale cache를 피한다. */
    public McpConnection lockForClient(UUID id, String clientId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Connection lock requires transaction");
        var owners =
                jdbc.query(
                        "select user_id,registered_client_id from mcp_connection where id=?",
                        (rs, n) -> new Owner(rs.getObject(1, UUID.class), rs.getString(2)),
                        id);
        if (owners.isEmpty() || !owners.getFirst().clientId().equals(clientId)) return null;
        lifecycle.lock(owners.getFirst().userId());
        return connections.findByIdForUpdate(id).orElse(null);
    }

    public void revokeLocked(McpConnection connection) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Connection revoke requires transaction");
        connection.revoke(Instant.now());
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp where id=?",
                connection.getAuthorizationId());
        connections.saveAndFlush(connection);
    }

    public boolean revokeOwned(UUID userId, UUID connectionId) {
        return Boolean.TRUE.equals(
                transaction.execute(
                        status -> {
                            lifecycle.lock(userId);
                            var owners =
                                    jdbc.queryForList(
                                            "select user_id from mcp_connection where id=?",
                                            UUID.class,
                                            connectionId);
                            if (owners.isEmpty() || !owners.getFirst().equals(userId)) return false;
                            var connection =
                                    connections.findByIdForUpdate(connectionId).orElse(null);
                            if (connection == null) return false;
                            revokeLocked(connection);
                            return true;
                        }));
    }

    /** 자신의 유효한 연결과 표시 정보만 한 번에 조회하며 credential column은 읽지 않는다. */
    public List<ConnectionSummary> listActive(UUID userId) {
        return transaction.execute(status -> jdbc.query("""
                select c.id, client.client_name, c.authorized_scopes, c.connected_at
                from mcp_connection c
                join oauth2_registered_client client on client.id = c.registered_client_id
                join users u on u.id = c.user_id
                where c.user_id = ? and c.status = 'ACTIVE' and c.expires_at > current_timestamp
                  and u.status = 'ACTIVE'
                  and (u.access_revoked_at is null or c.approved_at > u.access_revoked_at)
                order by c.connected_at desc, c.id
                """, (row, index) -> new ConnectionSummary(
                row.getObject("id", UUID.class), row.getString("client_name"),
                List.of(row.getString("authorized_scopes").split(" ")),
                row.getTimestamp("connected_at").toInstant()), userId));
    }

    public ConnectionView findActiveFamily(String family) {
        return transaction.execute(
                status ->
                        connections
                                .findByAuthorizationId(family)
                                .filter(
                                        c ->
                                                c.isActiveFamily(family, Instant.now())
                                                        && activeAccount(c))
                                .map(this::view)
                                .orElse(null));
    }

    public boolean activeAccount(McpConnection connection) {
        return users.findAccessState(connection.getUserId())
                .filter(
                        user ->
                                user.getStatus() == UserStatus.ACTIVE
                                        && (user.getAccessRevokedAt() == null
                                                || connection
                                                        .getApprovedAt()
                                                        .isAfter(user.getAccessRevokedAt())))
                .isPresent();
    }

    private ConnectionView view(McpConnection connection) {
        return new ConnectionView(
                connection.getId(),
                connection.getUserId(),
                connection.getRegisteredClientId(),
                connection.getAuthorizationId(),
                connection.scopes(),
                connection.getConnectedAt(),
                connection.getExpiresAt());
    }

    private record Owner(UUID userId, String clientId) {}

    public record ConnectionSummary(UUID id, String clientName, List<String> scopes, Instant connectedAt) {}

    public record ConnectionView(
            UUID id,
            UUID userId,
            String registeredClientId,
            String authorizationId,
            Set<String> scopes,
            Instant connectedAt,
            Instant expiresAt) {}
}
