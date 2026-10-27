package com.java.bukae.config;

import com.java.bukae.security.mcp.*;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.McpConnectionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.auth.McpConnectionService;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.transaction.PlatformTransactionManager;

@Configuration(proxyBeanMethods = false)
@ConditionalOnProperty(name = "app.mcp.auth.enabled", havingValue = "true")
public class McpAuthorizationPersistenceConfig {
    @Bean
    RegisteredClientRepository mcpRegisteredClients(JdbcTemplate jdbc, @Value("${app.mcp.dcr.enabled:false}") boolean dcrEnabled) {
        var clients = new JdbcRegisteredClientRepository(jdbc);
        var ids = jdbc.queryForList("select id from oauth2_registered_client", String.class);
        if (ids.isEmpty() && !dcrEnabled)
            throw new IllegalStateException(
                    "MCP requires a registered client when DCR is disabled");
        ids.forEach(id -> McpClientPolicy.validate(clients.findById(id)));
        return clients;
    }

    @Bean
    OAuth2AuthorizationConsentService mcpAuthorizationConsents(
            JdbcTemplate jdbc, RegisteredClientRepository clients,
            McpConnectionService connections, PlatformTransactionManager manager) {
        return new McpExplicitConsentService(new JdbcOAuth2AuthorizationConsentService(jdbc, clients), connections, manager);
    }

    @Bean
    McpCredentialCipher mcpCredentialCipher(@Value("${app.mcp.auth.encryption-key}") String key) {
        return new McpCredentialCipher(key);
    }

    @Bean
    EncryptedMcpAuthorizationService encryptedMcpAuthorizations(
            JdbcTemplate jdbc,
            RegisteredClientRepository clients,
            McpCredentialCipher cipher,
            PlatformTransactionManager manager) {
        return new EncryptedMcpAuthorizationService(jdbc, clients, cipher, manager);
    }

    @Bean
    McpConnectionService mcpConnections(
            McpConnectionRepository connections,
            UserRepository users,
            AccountLifecycleFence fence,
            JdbcTemplate jdbc,
            PlatformTransactionManager manager) {
        return new McpConnectionService(connections, users, fence, jdbc, manager);
    }

    @Bean
    McpCredentialCleanupService mcpCredentialCleanup(JdbcTemplate jdbc,
            McpConnectionService connections, PlatformTransactionManager manager) {
        return new McpCredentialCleanupService(jdbc, connections, manager);
    }

    @Bean(initMethod = "start", destroyMethod = "close")
    McpCredentialCleanupScheduler mcpCredentialCleanupScheduler(McpCredentialCleanupService cleanup) {
        return new McpCredentialCleanupScheduler(cleanup);
    }

    @Bean
    @Primary
    McpAuthorizationService managedMcpAuthorizations(
            EncryptedMcpAuthorizationService raw,
            McpConnectionService connections,
            JdbcTemplate jdbc,
            PlatformTransactionManager manager) {
        return new McpAuthorizationService(raw, connections, jdbc, manager);
    }
}
