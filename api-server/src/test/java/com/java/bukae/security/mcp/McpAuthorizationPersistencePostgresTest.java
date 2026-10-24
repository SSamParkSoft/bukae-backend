package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.Base64;
import java.util.Set;

@Tag("postgres")
@Testcontainers
class McpAuthorizationPersistencePostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @Test
    void standardSasModelRoundTripsEncryptedAndFindsByDigestAfterServiceRestart() {
        var dataSource =
                new DriverManagerDataSource(
                        POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        var timezone = new java.util.Properties();
        timezone.setProperty("options", "-c TimeZone=Pacific/Honolulu");
        dataSource.setConnectionProperties(timezone);
        new JdbcTemplate(dataSource).execute("CREATE TABLE users (id uuid PRIMARY KEY)");
        new ResourceDatabasePopulator(
                        new FileSystemResource("../ops/database/2026-10-24-mcp-oauth.sql"))
                .execute(dataSource);
        var jdbc = new JdbcTemplate(dataSource);
        var client =
                RegisteredClient.withId("db-client")
                        .clientId("client")
                        .clientSecret("{noop}fixture")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                        .redirectUri("https://client.example/callback")
                        .scope("reference:read")
                        .build();
        var clients = new JdbcRegisteredClientRepository(jdbc);
        clients.save(client);
        var transactions =
                new org.springframework.jdbc.datasource.DataSourceTransactionManager(dataSource);
        var cipher = new McpCredentialCipher(Base64.getEncoder().encodeToString(new byte[32]));
        var service = new EncryptedMcpAuthorizationService(jdbc, clients, cipher, transactions);
        var now = Instant.now().truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
        var request =
                OAuth2AuthorizationRequest.authorizationCode()
                        .authorizationUri("https://api.example/oauth2/authorize")
                        .clientId(client.getClientId())
                        .redirectUri("https://client.example/callback")
                        .state("browser-state")
                        .additionalParameters(p -> p.put("code_challenge", "challenge-secret"))
                        .build();
        var authorization =
                OAuth2Authorization.withRegisteredClient(client)
                        .id("family")
                        .principalName("user")
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizedScopes(Set.of("reference:read"))
                        .attribute(OAuth2AuthorizationRequest.class.getName(), request)
                        .attribute("state", "consent-state")
                        .token(new OAuth2AuthorizationCode("raw-code", now, now.plusSeconds(300)))
                        .accessToken(
                                new OAuth2AccessToken(
                                        OAuth2AccessToken.TokenType.BEARER,
                                        "raw-access",
                                        now,
                                        now.plusSeconds(600)))
                        .refreshToken(
                                new OAuth2RefreshToken("raw-refresh", now, now.plusSeconds(3600)))
                        .build();
        service.save(authorization);
        var row = jdbc.queryForMap("select * from oauth2_authorization where id='family'");
        assertThat(row.toString())
                .doesNotContain(
                        "raw-code",
                        "raw-refresh",
                        "raw-access",
                        "challenge-secret",
                        "consent-state");
        var restarted = new EncryptedMcpAuthorizationService(jdbc, clients, cipher, transactions);
        assertThat(restarted.findById("family").getRefreshToken().getToken().getExpiresAt())
                .isEqualTo(now.plusSeconds(3600));
        assertThat(restarted.findById("family").getRefreshToken().getToken().getTokenValue())
                .isEqualTo("raw-refresh");
        for (var token : Set.of("raw-code", "raw-access", "raw-refresh", "consent-state")) {
            assertThat(restarted.findByToken(token, null).getId()).isEqualTo("family");
        }
        assertThat(restarted.findByToken("raw-refresh", OAuth2TokenType.ACCESS_TOKEN)).isNull();
        assertThat(restarted.findByToken("unknown", null)).isNull();
        var restoredRequest =
                (OAuth2AuthorizationRequest)
                        restarted
                                .findById("family")
                                .getAttribute(OAuth2AuthorizationRequest.class.getName());
        assertThat(restoredRequest.getAdditionalParameters())
                .containsEntry("code_challenge", "challenge-secret");
        restarted.save(
                OAuth2Authorization.from(authorization)
                        .refreshToken(
                                new OAuth2RefreshToken("next-refresh", now, now.plusSeconds(3600)))
                        .build());
        assertThat(restarted.findByToken("raw-refresh", OAuth2TokenType.REFRESH_TOKEN)).isNull();
        assertThat(restarted.findByToken("next-refresh", OAuth2TokenType.REFRESH_TOKEN))
                .isNotNull();
        assertThatThrownBy(
                        () ->
                                new EncryptedMcpAuthorizationService(
                                        jdbc,
                                        clients,
                                        new McpCredentialCipher(
                                                Base64.getEncoder().encodeToString(new byte[16])),
                                        transactions))
                .isInstanceOf(IllegalArgumentException.class);
        var outer = new org.springframework.transaction.support.TransactionTemplate(transactions);
        outer.executeWithoutResult(
                status -> {
                    restarted.save(
                            OAuth2Authorization.withRegisteredClient(client)
                                    .id("rollback-family")
                                    .principalName("user")
                                    .authorizationGrantType(
                                            AuthorizationGrantType.AUTHORIZATION_CODE)
                                    .refreshToken(
                                            new OAuth2RefreshToken(
                                                    "rollback-refresh", now, now.plusSeconds(3600)))
                                    .build());
                    status.setRollbackOnly();
                });
        assertThat(restarted.findById("rollback-family")).isNull();
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from mcp_authorization_token_lookup where"
                                        + " authorization_id='rollback-family'",
                                Integer.class))
                .isZero();
        restarted.remove(restarted.findById("family"));
        assertThat(restarted.findByToken("raw-access", null)).isNull();
    }
}
