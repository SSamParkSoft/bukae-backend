package com.java.bukae.security.mcp;

import com.java.bukae.user.entity.auth.McpConnection;
import com.java.bukae.user.service.auth.McpConnectionService;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.*;
import java.util.function.Supplier;

/** 연결, SAS token 저장, 소모 refresh 기록을 기존 JPA transaction manager 하나로 묶는다. */
public final class McpAuthorizationService implements OAuth2AuthorizationService {
    public static final String CONNECTION_ATTRIBUTE = "bukae.mcp.connection_id";
    private final EncryptedMcpAuthorizationService authorizations;
    private final McpConnectionService connections;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public McpAuthorizationService(
            EncryptedMcpAuthorizationService authorizations,
            McpConnectionService connections,
            JdbcTemplate jdbc,
            PlatformTransactionManager manager) {
        this.authorizations = authorizations;
        this.connections = connections;
        this.jdbc = jdbc;
        transaction = new TransactionTemplate(manager);
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        transaction.executeWithoutResult(
                status -> {
                    // Match refresh/reconnect/cleanup lock order, including grants waiting for consent.
                    connections.lockPair(UUID.fromString(authorization.getPrincipalName()),
                            authorization.getRegisteredClientId());
                    jdbc.queryForList("select id from oauth2_authorization where id=? for update",
                            String.class, authorization.getId());
                    var previous = authorizations.findById(authorization.getId());
                    var code = authorization.getToken(OAuth2AuthorizationCode.class);
                    String existingId = authorization.getAttribute(CONNECTION_ATTRIBUTE);
                    OAuth2Authorization stored = authorization;
                    McpConnection connection = null;
                    if (code != null && existingId == null) {
                        connection =
                                connections.activate(
                                        UUID.fromString(authorization.getPrincipalName()),
                                        authorization.getRegisteredClientId(),
                                        authorization.getId(),
                                        authorization.getAuthorizedScopes());
                        connections.renewLocked(connection, authorization.getId(), code.getToken().getExpiresAt());
                        stored =
                                OAuth2Authorization.from(stored)
                                        .attribute(
                                                CONNECTION_ATTRIBUTE, connection.getId().toString())
                                        .build();
                    } else if (existingId != null) {
                        connection = connections.findConnection(UUID.fromString(existingId));
                    }
                    if (connection != null && stored.getRefreshToken() != null) {
                        var refresh = stored.getRefreshToken().getToken();
                        boolean issued = previous == null || previous.getRefreshToken() == null
                                || !previous.getRefreshToken().getToken().getTokenValue()
                                        .equals(refresh.getTokenValue());
                        if (issued) {
                            if (refresh.getExpiresAt() == null) throw new IllegalStateException("Refresh deadline required");
                            connections.renewLocked(connection, stored.getId(), refresh.getExpiresAt());
                        }
                    }
                    if (connection != null && stored.getRefreshToken() == null
                            && stored.getAccessToken() != null && stored.getAccessToken().isActive()) {
                        var access = stored.getAccessToken().getToken();
                        boolean issued = previous == null || previous.getAccessToken() == null
                                || !previous.getAccessToken().getToken().getTokenValue().equals(access.getTokenValue());
                        if (issued) {
                            // Code-only clients have no refresh deadline. Successful exchange starts
                            // the full access lifetime, even near code expiry; unexchanged codes stay at five minutes.
                            if (access.getExpiresAt() == null) throw new IllegalStateException("Access deadline required");
                            connections.renewLocked(connection, stored.getId(), access.getExpiresAt());
                        }
                    }
                    authorizations.save(stored);
                    if (connection != null && (!connection.getStatus().equals("ACTIVE")
                            || !connection.getAuthorizationId().equals(stored.getId())))
                        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp where id=?", stored.getId());
                });
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return authorizations.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType type) {
        return authorizations.findByToken(token, type);
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        authorizations.remove(authorization);
    }

    /** provider 실행 전에 연결과 authorization을 잠근다. 오류 응답은 replay 철회 commit 뒤에 던진다. */
    public Authentication exchange(Authentication request, Supplier<Authentication> provider) {
        Outcome outcome =
                transaction.execute(
                        status -> {
                            boolean refresh =
                                    request instanceof OAuth2RefreshTokenAuthenticationToken;
                            String raw =
                                    refresh
                                            ? ((OAuth2RefreshTokenAuthenticationToken) request)
                                                    .getRefreshToken()
                                            : ((OAuth2AuthorizationCodeAuthenticationToken) request)
                                                    .getCode();
                            OAuth2TokenType type =
                                    refresh
                                            ? OAuth2TokenType.REFRESH_TOKEN
                                            : new OAuth2TokenType("code");
                            var client = authenticatedClient(request);
                            var authorization = authorizations.findByToken(raw, type);
                            Spent spent = refresh ? spent(raw) : null;
                            if (authorization == null && spent == null) return Outcome.rejected();
                            String family =
                                    authorization != null
                                            ? authorization.getId()
                                            : spent.authorizationId();
                            UUID connectionId =
                                    authorization != null
                                            ? UUID.fromString(
                                                    authorization.getAttribute(
                                                            CONNECTION_ATTRIBUTE))
                                            : spent.connectionId();
                            var connection =
                                    connections.lockForClient(
                                            connectionId, client.getRegisteredClient().getId());
                            if (connection == null) return Outcome.rejected();
                            jdbc.queryForList(
                                    "select id from oauth2_authorization where id=? for update",
                                    String.class,
                                    family);
                            if (!connection.isActiveFamily(family, Instant.now())
                                    || !connections.activeAccount(connection))
                                return Outcome.rejected();
                            authorization = authorizations.findByToken(raw, type);
                            if (refresh && spent(raw) != null) {
                                connections.revokeLocked(connection);
                                return Outcome.rejected();
                            }
                            if (authorization == null) return Outcome.rejected();
                            if (!refresh
                                    && authorization
                                            .getToken(OAuth2AuthorizationCode.class)
                                            .isInvalidated()) {
                                connections.revokeLocked(connection);
                                return Outcome.rejected();
                            }
                            try {
                                Authentication result = provider.get();
                                if (refresh)
                                    jdbc.update(
                                            "insert into"
                                                + " mcp_spent_refresh(token_hash,connection_id,authorization_id,expires_at)"
                                                + " values (?,?,?,?) on conflict do nothing",
                                            EncryptedMcpAuthorizationService.digest(raw),
                                            connectionId,
                                            family,
                                            Timestamp.from(connection.getExpiresAt()));
                                return new Outcome(result, null);
                            } catch (OAuth2AuthenticationException error) {
                                // SAS may persist code invalidation before reporting invalid_grant.
                                // Preserve that commit.
                                return new Outcome(null, error);
                            }
                        });
        if (outcome.error() != null) throw outcome.error();
        return outcome.authentication();
    }

    public Authentication revoke(OAuth2TokenRevocationAuthenticationToken request, Supplier<Authentication> provider) {
        Outcome outcome = transaction.execute(status -> {
            var client = authenticatedClient(request);
            var authorization = authorizations.findByToken(request.getToken(), OAuth2TokenType.ACCESS_TOKEN);
            if (authorization == null) authorization = authorizations.findByToken(request.getToken(), OAuth2TokenType.REFRESH_TOKEN);
            if (authorization == null) authorization = authorizations.findAccessAuthorizationByDigest(request.getToken());
            var spent = spent(request.getToken());
            // SAS consent state/code are not RFC7009 bearer credentials. Return generic success
            // without delegating a state value to SAS's broad findByToken(null) lookup.
            if (authorization == null && spent == null) return new Outcome(request, null);
            String family = authorization != null ? authorization.getId() : spent.authorizationId();
            String attribute = authorization == null ? null : authorization.getAttribute(CONNECTION_ATTRIBUTE);
            if (authorization != null && attribute == null) return new Outcome(request, null);
            UUID id = authorization != null ? UUID.fromString(attribute) : spent.connectionId();
            var connection = connections.lockForClient(id, client.getRegisteredClient().getId());
            if (connection == null) return new Outcome(request, null);
            jdbc.queryForList("select id from oauth2_authorization where id=? for update", String.class, family);
            if (connection.getAuthorizationId().equals(family)) connections.revokeLocked(connection);
            try { return new Outcome(provider.get(), null); }
            catch (OAuth2AuthenticationException error) { return new Outcome(null, error); }
        });
        if (outcome.error() != null) throw outcome.error();
        return outcome.authentication();
    }

    private Spent spent(String raw) {
        var rows =
                jdbc.query(
                        "select connection_id,authorization_id from mcp_spent_refresh where"
                                + " token_hash=?",
                        (rs, n) -> new Spent(rs.getObject(1, UUID.class), rs.getString(2)),
                        EncryptedMcpAuthorizationService.digest(raw));
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static OAuth2ClientAuthenticationToken authenticatedClient(Authentication request) {
        if (!(request.getPrincipal() instanceof OAuth2ClientAuthenticationToken client)
                || !client.isAuthenticated()
                || client.getRegisteredClient() == null)
            throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
        return client;
    }

    public static OAuth2AuthenticationException invalidGrant() {
        return new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
    }

    private record Spent(UUID connectionId, String authorizationId) {}

    private record Outcome(Authentication authentication, OAuth2AuthenticationException error) {
        static Outcome rejected() {
            return new Outcome(null, invalidGrant());
        }
    }
}
