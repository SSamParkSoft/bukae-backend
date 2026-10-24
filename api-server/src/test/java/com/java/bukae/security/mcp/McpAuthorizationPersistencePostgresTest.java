package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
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
        var admin = new JdbcTemplate(new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword()));
        admin.execute("CREATE ROLE anon NOLOGIN");
        admin.execute("CREATE ROLE authenticated NOLOGIN");
        admin.execute("CREATE ROLE public_probe NOLOGIN");
        admin.execute("CREATE ROLE mcp_fixture_owner LOGIN PASSWORD 'fixture-only'");
        admin.execute("GRANT USAGE, CREATE ON SCHEMA public TO mcp_fixture_owner");
        // Reproduce Supabase's legacy defaults, including PUBLIC inheritance as a separate leak path.
        admin.execute("ALTER DEFAULT PRIVILEGES FOR ROLE mcp_fixture_owner IN SCHEMA public "
                + "GRANT ALL ON TABLES TO PUBLIC, anon, authenticated");
        var dataSource = new DriverManagerDataSource(
                POSTGRES.getJdbcUrl(), "mcp_fixture_owner", "fixture-only");
        var timezone = new java.util.Properties();
        timezone.setProperty("options", "-c TimeZone=Pacific/Honolulu");
        dataSource.setConnectionProperties(timezone);
        new JdbcTemplate(dataSource).execute("CREATE TABLE users (id uuid PRIMARY KEY)");
        var jdbc = new JdbcTemplate(dataSource);
        assertThat(jdbc.queryForObject("select rolsuper from pg_roles where rolname=current_user", Boolean.class)).isFalse();
        jdbc.execute("CREATE TABLE default_acl_probe (id integer)");
        assertThat(jdbc.queryForObject("select has_table_privilege('anon','default_acl_probe','SELECT')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select has_table_privilege('authenticated','default_acl_probe','INSERT')", Boolean.class)).isTrue();
        assertThat(jdbc.queryForObject("select has_table_privilege('public_probe','default_acl_probe','SELECT')", Boolean.class)).isTrue();
        jdbc.execute("DROP TABLE default_acl_probe");
        var schema = new ResourceDatabasePopulator(
                new FileSystemResource("../ops/database/2026-10-24-mcp-oauth.sql"));
        // PostgreSQL parses the whole canonical script, including dollar-quoted DO blocks.
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(dataSource);
        assertBackendOnlyTables(admin, jdbc);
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

    private void assertBackendOnlyTables(JdbcTemplate admin, JdbcTemplate owner) {
        for (String table : Set.of("oauth2_registered_client", "oauth2_authorization",
                "oauth2_authorization_consent", "mcp_authorization_token_lookup", "mcp_connection", "mcp_spent_refresh")) {
            assertThat(owner.queryForObject("select relrowsecurity from pg_class where oid=?::regclass",
                    Boolean.class, "public." + table)).as(table + " RLS").isTrue();
            assertThat(owner.queryForObject("select relforcerowsecurity from pg_class where oid=?::regclass",
                    Boolean.class, "public." + table)).as(table + " owner bypass").isFalse();
            for (String role : Set.of("anon", "authenticated", "public_probe")) {
                for (String privilege : Set.of("SELECT", "INSERT", "UPDATE", "DELETE", "TRUNCATE", "REFERENCES", "TRIGGER")) {
                    assertThat(owner.queryForObject("select has_table_privilege(?,?,?)", Boolean.class,
                            role, "public." + table, privilege)).as(role + " " + table + " " + privilege).isFalse();
                }
                // has_table_privilege checks the ACL. Executing as each role also guards against RLS/ACL drift.
                admin.execute((org.springframework.jdbc.core.ConnectionCallback<Void>) connection -> {
                    try (var statement = connection.createStatement()) {
                        statement.execute("SET ROLE " + role);
                        String key = table.equals("oauth2_registered_client") || table.equals("oauth2_authorization")
                                || table.equals("mcp_connection") ? "id" : table.equals("oauth2_authorization_consent")
                                ? "principal_name" : "token_hash";
                        for (String sql : Set.of("SELECT 1 FROM public." + table,
                                "INSERT INTO public." + table + " DEFAULT VALUES",
                                "UPDATE public." + table + " SET " + key + "=" + key + " WHERE false",
                                "DELETE FROM public." + table + " WHERE false")) {
                            assertThatThrownBy(() -> statement.execute(sql)).as(role + " " + sql)
                                    .isInstanceOf(java.sql.SQLException.class)
                                    .extracting(failure -> ((java.sql.SQLException) failure).getSQLState()).isEqualTo("42501");
                        }
                    } finally {
                        try (var reset = connection.createStatement()) { reset.execute("RESET ROLE"); }
                    }
                    return null;
                });
            }
        }
    }
}
