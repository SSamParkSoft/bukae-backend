package com.java.bukae.user.entity.auth;

import jakarta.persistence.*;

import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/** 연결 ID는 유지하되 재동의마다 authorization family를 교체해 과거 토큰의 부활을 막는다. */
@Entity
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
@Table(
        name = "mcp_connection",
        uniqueConstraints =
                @UniqueConstraint(
                        name = "uk_mcp_connection_user_client",
                        columnNames = {"user_id", "registered_client_id"}))
public class McpConnection {
    @Id private UUID id;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "registered_client_id", nullable = false, length = 100)
    private String registeredClientId;

    @Column(name = "authorization_id", nullable = false, length = 100)
    private String authorizationId;

    @Column(name = "authorized_scopes", nullable = false, length = 1000)
    private String authorizedScopes;

    @Column(nullable = false, length = 20)
    private String status;

    @Column(name = "connected_at", nullable = false)
    private Instant connectedAt;

    @Column(name = "approved_at", nullable = false)
    private Instant approvedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Column(name = "revoked_at")
    private Instant revokedAt;

    public static McpConnection create(
            UUID userId, String clientId, String authorizationId, Set<String> scopes, Instant now) {
        var connection = new McpConnection();
        connection.id = UUID.randomUUID();
        connection.userId = userId;
        connection.registeredClientId = clientId;
        connection.activate(authorizationId, scopes, now);
        return connection;
    }

    public void activate(String family, Set<String> scopes, Instant now) {
        authorizationId = family;
        authorizedScopes = String.join(" ", new java.util.TreeSet<>(scopes));
        status = "ACTIVE";
        connectedAt = now;
        approvedAt = now;
        // Code-only approval must expire if the client never exchanges the code.
        expiresAt = now.plusSeconds(300);
        revokedAt = null;
    }

    /** Current-family refresh issuance moves the deadline; revoked/replaced families cannot renew. */
    public void renew(String family, Instant deadline, Instant now) {
        if (!isActiveFamily(family, now)) throw new IllegalStateException("Inactive MCP family");
        expiresAt = deadline;
    }

    public void revoke(Instant now) {
        status = "REVOKED";
        revokedAt = now;
    }

    public boolean isActiveFamily(String family, Instant now) {
        return status.equals("ACTIVE") && authorizationId.equals(family) && now.isBefore(expiresAt);
    }

    public Set<String> scopes() {
        return Set.of(authorizedScopes.split(" "));
    }
}
