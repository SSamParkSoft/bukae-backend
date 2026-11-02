package com.java.bukae.security.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.*;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.oauth2.server.authorization.client.JdbcRegisteredClientRepository;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

@Tag("postgres")
@Testcontainers
class McpDcrRegistrationPostgresTest {
    @Container static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void concurrentRegistrationsKeepCapAndRoundTripPublicAndSecretClientsWithoutDeduplication() throws Exception {
        var source = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        new ResourceDatabasePopulator(new ClassPathResource("org/springframework/security/oauth2/server/authorization/client/oauth2-registered-client-schema.sql")).execute(source);
        var jdbc = new JdbcTemplate(source);
        var clients = new JdbcRegisteredClientRepository(jdbc);
        var manager = new DataSourceTransactionManager(source);
        var json = new ObjectMapper();
        var request = McpDcrRequest.parse(json.readTree("{\"redirect_uris\":[\"" + McpDcrRedirectPolicy.CLAUDE + "\"],\"token_endpoint_auth_method\":\"none\"}"));
        var service = new McpDcrService(jdbc, clients, manager, 3);
        var one = service.register(request);
        var two = service.register(request);
        assertThat(one.get("client_id")).isNotEqualTo(two.get("client_id"));
        assertThat(one).doesNotContainKeys("client_secret", "client_secret_expires_at", "registration_access_token", "registration_client_uri");
        var loaded = clients.findByClientId((String)one.get("client_id"));
        assertThat(loaded.getClientSettings().<Boolean>getSetting(McpClientPolicy.DYNAMIC_SETTING)).isTrue();
        McpClientPolicy.validate(loaded);
        var secretRequest = McpDcrRequest.parse(json.readTree("{\"redirect_uris\":[\"" + McpDcrRedirectPolicy.CHATGPT + "\"]}"));
        var secret = service.register(secretRequest);
        assertThat(secret.get("client_secret")).isNotNull();
        assertThat(clients.findByClientId((String)secret.get("client_id")).getClientSecret()).startsWith("{bcrypt}")
                .doesNotContain((String)secret.get("client_secret"));
        // Explicit upgrade targets public/confidential IDs, leaving unrelated installations intact.
        String upgrade = java.nio.file.Files.readString(java.nio.file.Path.of(
                "../ops/database/2026-11-02-mcp-reference-create-clients.sql"))
                .replace(":'client_ids'", "'[\"" + one.get("client_id") + "\",\"" + secret.get("client_id") + "\"]'");
        var originalSettings = loaded.getClientSettings().getSettings();
        jdbc.execute(upgrade);
        jdbc.execute(upgrade);
        for (Object id : List.of(one.get("client_id"), secret.get("client_id"))) {
            var upgraded = clients.findByClientId((String) id);
            assertThat(upgraded.getScopes()).containsExactlyInAnyOrder("reference:read", "reference:create");
            McpClientPolicy.validate(upgraded);
        }
        assertThat(clients.findByClientId((String) one.get("client_id")).getClientSettings().getSettings())
                .isEqualTo(originalSettings);
        assertThat(clients.findByClientId((String) two.get("client_id")).getScopes()).containsExactly("reference:read");
        // Multiple service instances model the multi-process count+save race on one PostgreSQL lock.
        jdbc.update("delete from oauth2_registered_client where client_id=?", secret.get("client_id"));
        var start = new CountDownLatch(1);
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts = new ArrayList<Future<Boolean>>();
            for (int i=0; i<8; i++) attempts.add(executor.submit(() -> {
                start.await();
                try { new McpDcrService(jdbc, new JdbcRegisteredClientRepository(jdbc), manager, 3).register(request); return true; }
                catch (McpDcrService.CapacityExceeded full) { return false; }
            }));
            start.countDown();
            int successes = 0;
            for (var attempt : attempts) if (attempt.get(20, TimeUnit.SECONDS)) successes++;
            assertThat(successes).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("select count(*) from oauth2_registered_client", Integer.class)).isEqualTo(3);
        // A new service/repository sees persisted registrations; there is no registration TTL cleanup.
        assertThat(new JdbcRegisteredClientRepository(jdbc).findByClientId((String)one.get("client_id"))).isNotNull();
    }
}
