package com.java.bukae.security.mcp;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import java.util.LinkedHashMap;
import java.util.Map;

/** 등록은 앱 설정만 저장한다. 사용자 grant/connection은 동의 완료 전에 만들지 않는다. */
public final class McpDcrService {
    private static final Logger log = LoggerFactory.getLogger(McpDcrService.class);
    private final JdbcTemplate jdbc;
    private final RegisteredClientRepository clients;
    private final TransactionTemplate transaction;
    private final int maximumClients;

    public McpDcrService(JdbcTemplate jdbc, RegisteredClientRepository clients,
            PlatformTransactionManager manager, int maximumClients) {
        if (maximumClients < 1 || maximumClients > 100000) throw new IllegalArgumentException("DCR client cap must be between 1 and 100000");
        this.jdbc = jdbc;
        this.clients = clients;
        this.transaction = new TransactionTemplate(manager);
        this.transaction.setTimeout(10);
        this.maximumClients = maximumClients;
    }

    public Map<String, Object> register(McpDcrRequest request) {
        var issued = McpClientPolicy.create(request.name(), request.redirects(), request.method(), request.grants(), true, request.scopes());
        transaction.executeWithoutResult(status -> {
            // Transaction-scoped PostgreSQL lock serializes count+save across backend instances.
            jdbc.execute("set local lock_timeout = '3s'");
            jdbc.execute("set local statement_timeout = '8s'");
            jdbc.execute("select pg_advisory_xact_lock(5931031768713933394)");
            Long count = jdbc.queryForObject("select count(*) from oauth2_registered_client "
                    + "where client_settings::jsonb ->> '" + McpClientPolicy.DYNAMIC_SETTING + "' = 'true'", Long.class);
            if (count == null || count >= maximumClients) {
                // Fixed operational marker; no registration metadata or credentials enter logs.
                log.warn("MCP_DCR_CAPACITY_REACHED: new registration rejected");
                throw new CapacityExceeded();
            }
            clients.save(issued.client());
        });
        var client = issued.client();
        var result = new LinkedHashMap<String, Object>();
        result.put("client_id", client.getClientId());
        result.put("client_id_issued_at", client.getClientIdIssuedAt().getEpochSecond());
        result.put("client_name", client.getClientName());
        result.put("redirect_uris", client.getRedirectUris());
        result.put("token_endpoint_auth_method", request.method());
        result.put("grant_types", client.getAuthorizationGrantTypes().stream().map(value -> value.getValue()).sorted().toList());
        result.put("response_types", java.util.List.of("code"));
        result.put("scope", McpScopePolicy.format(client.getScopes()));
        if (issued.secret() != null) {
            result.put("client_secret", issued.secret());
            result.put("client_secret_expires_at", 0);
        }
        return result;
    }

    public static final class CapacityExceeded extends RuntimeException {}
}
