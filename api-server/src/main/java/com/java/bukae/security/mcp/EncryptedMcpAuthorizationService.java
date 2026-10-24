package com.java.bukae.security.mcp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.sql.ResultSet;
import java.sql.Types;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;

/** SAS 모델/mapper를 유지하고 credential column 암호화 및 equality lookup만 대체한다. */
public final class EncryptedMcpAuthorizationService implements OAuth2AuthorizationService {
    // SAS 1.5.8 parameters mapper의 순서. PostgreSQL round-trip이 업그레이드 시 계약을 보호한다.
    private static final Map<Integer, String> ENCRYPTED_COLUMNS =
            Map.ofEntries(
                    Map.entry(5, "attributes"), Map.entry(6, "state"),
                    Map.entry(7, "authorization_code_value"),
                            Map.entry(10, "authorization_code_metadata"),
                    Map.entry(11, "access_token_value"), Map.entry(14, "access_token_metadata"),
                    Map.entry(17, "oidc_id_token_value"), Map.entry(20, "oidc_id_token_metadata"),
                    Map.entry(21, "refresh_token_value"), Map.entry(24, "refresh_token_metadata"),
                    Map.entry(25, "user_code_value"), Map.entry(28, "user_code_metadata"),
                    Map.entry(29, "device_code_value"), Map.entry(32, "device_code_metadata"));
    private final JdbcTemplate jdbc;
    private final JdbcOAuth2AuthorizationService delegate;
    private final TransactionTemplate transaction;

    public EncryptedMcpAuthorizationService(
            JdbcTemplate jdbc,
            RegisteredClientRepository clients,
            McpCredentialCipher cipher,
            PlatformTransactionManager transactionManager) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactionManager);
        this.delegate = new JdbcOAuth2AuthorizationService(jdbc, clients);
        var parameters = new JdbcOAuth2AuthorizationService.OAuth2AuthorizationParametersMapper();
        delegate.setAuthorizationParametersMapper(
                authorization -> {
                    var values = parameters.apply(authorization);
                    ENCRYPTED_COLUMNS.forEach(
                            (index, column) -> {
                                Object raw = values.get(index).getValue();
                                String value =
                                        raw instanceof byte[] bytes
                                                ? new String(bytes, StandardCharsets.UTF_8)
                                                : (String) raw;
                                values.set(
                                        index,
                                        new SqlParameterValue(
                                                Types.VARCHAR,
                                                cipher.encrypt(
                                                        value,
                                                        authorization.getId() + ":" + column)));
                            });
                    return values;
                });
        var rows = new JdbcOAuth2AuthorizationService.OAuth2AuthorizationRowMapper(clients);
        delegate.setAuthorizationRowMapper(
                (result, rowNumber) -> {
                    String id = result.getString("id");
                    // SAS reads text columns through getString. Intercept only the audited
                    // credential columns;
                    // timestamps/client identifiers and the native SAS JSON deserializer remain
                    // unchanged.
                    ResultSet decrypted =
                            (ResultSet)
                                    Proxy.newProxyInstance(
                                            ResultSet.class.getClassLoader(),
                                            new Class<?>[] {ResultSet.class},
                                            (proxy, method, args) -> {
                                                try {
                                                    Object value = method.invoke(result, args);
                                                    if (method.getName().equals("getString")
                                                            && args[0] instanceof String column
                                                            && ENCRYPTED_COLUMNS.containsValue(
                                                                    column)) {
                                                        return cipher.decrypt(
                                                                (String) value, id + ":" + column);
                                                    }
                                                    return value;
                                                } catch (InvocationTargetException error) {
                                                    throw error.getCause();
                                                }
                                            });
                    return rows.mapRow(decrypted, rowNumber);
                });
    }

    @Override
    public void save(OAuth2Authorization authorization) {
        transaction.executeWithoutResult(
                status -> {
                    delegate.save(authorization);
                    // Indexed retention deadline is plaintext metadata, never a credential. Pending
                    // consent has no native token timestamp, so its state gets the same ten minutes.
                    var deadline = java.time.Instant.now();
                    boolean credential = false;
                    for (var value : tokenValues(authorization).values()) {
                        var token = authorization.getToken(value);
                        if (token != null && token.getToken().getExpiresAt() != null) {
                            credential = true;
                            if (token.getToken().getExpiresAt().isAfter(deadline))
                                deadline = token.getToken().getExpiresAt();
                        }
                    }
                    if (!credential) deadline = deadline.plusSeconds(600);
                    jdbc.update("update oauth2_authorization set mcp_cleanup_after=greatest(?,coalesce("
                            + "(select max(expires_at) from mcp_authorization_token_lookup"
                            + " where authorization_id=? and token_type='access_token'),?)) where id=?",
                            java.sql.Timestamp.from(deadline), authorization.getId(),
                            java.sql.Timestamp.from(deadline), authorization.getId());
                    jdbc.update(
                            "delete from mcp_authorization_token_lookup where authorization_id = ?"
                                + " and token_type <> 'access_token'",
                            authorization.getId());
                    tokenValues(authorization)
                            .forEach(
                                    (type, value) -> {
                                        var token = authorization.getToken(value);
                                        java.time.Instant expiresAt =
                                                token == null
                                                                || token.getToken().getExpiresAt()
                                                                        == null
                                                        ? java.time.Instant.now().plusSeconds(600)
                                                        : token.getToken().getExpiresAt();
                                        jdbc.update(
                                                "insert into"
                                                    + " mcp_authorization_token_lookup(token_hash,"
                                                    + " token_type, authorization_id, expires_at)"
                                                    + " values (?, ?, ?, ?) on conflict"
                                                    + " (token_hash,token_type) do update set"
                                                    + " authorization_id=excluded.authorization_id,expires_at=excluded.expires_at",
                                                digest(value),
                                                type,
                                                authorization.getId(),
                                                java.sql.Timestamp.from(expiresAt));
                                    });
                });
    }

    @Override
    public void remove(OAuth2Authorization authorization) {
        transaction.executeWithoutResult(status -> delegate.remove(authorization));
    }

    @Override
    public OAuth2Authorization findById(String id) {
        return delegate.findById(id);
    }

    @Override
    public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
        if (token == null || token.isBlank()) return null;
        String sql =
                "select authorization_id from mcp_authorization_token_lookup where token_hash = ?";
        var ids =
                tokenType == null
                        ? jdbc.queryForList(sql, String.class, digest(token))
                        : jdbc.queryForList(
                                sql + " and token_type = ?",
                                String.class,
                                digest(token),
                                tokenType.getValue());
        if (ids.isEmpty() || ids.stream().distinct().count() != 1) return null;
        var authorization = findById(ids.getFirst());
        if (authorization == null) return null;
        // A rotation can commit between digest lookup and row load. Never return a newer grant
        // for an old credential; B also serializes the provider exchange with the connection lock.
        var values = tokenValues(authorization);
        return (tokenType == null
                        ? values.containsValue(token)
                        : token.equals(values.get(tokenType.getValue())))
                ? authorization
                : null;
    }

    /** refresh 후에도 유효한 이전 access JWT의 RFC7009 철회용 hash 조회. credential 복원에는 쓰지 않는다. */
    public OAuth2Authorization findAccessAuthorizationByDigest(String value) {
        var ids =
                jdbc.queryForList(
                        "select authorization_id from mcp_authorization_token_lookup where"
                            + " token_hash=? and token_type='access_token' and"
                            + " expires_at>current_timestamp",
                        String.class,
                        digest(value));
        return ids.size() == 1 ? findById(ids.getFirst()) : null;
    }

    public static String digest(String value) {
        try {
            return HexFormat.of()
                    .formatHex(
                            MessageDigest.getInstance("SHA-256")
                                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static Map<String, String> tokenValues(OAuth2Authorization authorization) {
        var values = new LinkedHashMap<String, String>();
        String state = authorization.getAttribute("state");
        if (state != null) values.put("state", state);
        for (var type :
                new String[] {
                    "code", "access_token", "refresh_token", "id_token", "user_code", "device_code"
                }) {
            var token =
                    switch (type) {
                        case "code" -> authorization.getToken(OAuth2AuthorizationCode.class);
                        case "access_token" -> authorization.getAccessToken();
                        case "refresh_token" -> authorization.getRefreshToken();
                        case "id_token" ->
                                authorization.getToken(
                                        org.springframework.security.oauth2.core.oidc.OidcIdToken
                                                .class);
                        case "user_code" ->
                                authorization.getToken(
                                        org.springframework.security.oauth2.core.OAuth2UserCode
                                                .class);
                        default ->
                                authorization.getToken(
                                        org.springframework.security.oauth2.core.OAuth2DeviceCode
                                                .class);
                    };
            if (token != null) values.put(type, token.getToken().getTokenValue());
        }
        return values;
    }
}
