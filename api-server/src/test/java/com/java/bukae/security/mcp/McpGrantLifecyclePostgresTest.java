package com.java.bukae.security.mcp;

import static org.assertj.core.api.Assertions.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.JpaConfig;
import com.java.bukae.config.McpAuthorizationServerConfig;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.McpConnectionRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.auth.McpConnectionService;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.SignedJWT;

import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.autoconfigure.context.PropertyPlaceholderAutoConfiguration;
import org.springframework.boot.autoconfigure.jackson.JacksonAutoConfiguration;
import org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration;
import org.springframework.boot.autoconfigure.web.servlet.WebMvcAutoConfiguration;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.context.runner.WebApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.FileSystemResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.server.authorization.*;
import org.springframework.security.oauth2.server.authorization.authentication.*;
import org.springframework.security.oauth2.server.authorization.client.*;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

@Tag("postgres")
@DataJpaTest
@Testcontainers
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    JpaConfig.class,
    AccountLifecycleFence.class,
    com.java.bukae.user.service.auth.RefreshTokenHasher.class,
    com.java.bukae.user.service.auth.RefreshSessionService.class
})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class McpGrantLifecyclePostgresTest {
    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
        r.add("spring.datasource.driver-class-name", () -> "org.postgresql.Driver");
        r.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        r.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
    }

    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired McpConnectionRepository connections;
    @Autowired AccountLifecycleFence fence;
    @Autowired PlatformTransactionManager manager;
    @Autowired com.java.bukae.user.service.auth.RefreshSessionService refreshSessions;
    McpAuthorizationService service;
    McpConnectionService product;
    RegisteredClient client;
    UUID userId;

    @BeforeEach
    void setup() {
        jdbc.execute(
                "DROP TABLE IF EXISTS mcp_spent_refresh, mcp_authorization_token_lookup,"
                        + " oauth2_authorization_consent, oauth2_authorization,"
                        + " oauth2_registered_client, mcp_connection CASCADE");
        var schema = new ResourceDatabasePopulator(
                new FileSystemResource("../ops/database/2026-10-24-mcp-oauth.sql"));
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(jdbc.getDataSource());
        var clients = new JdbcRegisteredClientRepository(jdbc);
        client =
                RegisteredClient.withId(UUID.randomUUID().toString())
                        .clientId(UUID.randomUUID().toString())
                        .clientSecret("{noop}fixture")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                        .redirectUri("https://client.example/callback")
                        .scope("reference:read")
                        .tokenSettings(TokenSettings.builder().reuseRefreshTokens(false)
                                .accessTokenTimeToLive(java.time.Duration.ofMinutes(10))
                                .refreshTokenTimeToLive(java.time.Duration.ofDays(7)).build())
                        .build();
        clients.save(client);
        var raw =
                new EncryptedMcpAuthorizationService(
                        jdbc,
                        clients,
                        new McpCredentialCipher(Base64.getEncoder().encodeToString(new byte[32])),
                        manager);
        product = new McpConnectionService(connections, users, fence, jdbc, manager);
        service = new McpAuthorizationService(raw, product, jdbc, manager);
        userId =
                new TransactionTemplate(manager)
                        .execute(
                                status ->
                                        users.saveAndFlush(
                                                        User.builder()
                                                                .email(
                                                                        UUID.randomUUID()
                                                                                + "@example.com")
                                                                .name("mcp-test")
                                                                .provider("test")
                                                                .providerId(
                                                                        UUID.randomUUID()
                                                                                .toString())
                                                                .build())
                                                .getId());
    }

    @Test
    void spentRefreshReplayCommitsRevocationAfterErrorAndReconnectNeverRevivesOldFamily() {
        var grant = issue("first");
        var connectionId = product.findActiveFamily(grant.getId()).id();
        exchangeRefresh("refresh-first", "next-refresh");
        assertThatThrownBy(() -> exchangeRefresh("refresh-first", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
        assertThatThrownBy(() -> exchangeRefresh("next-refresh", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        var reconnect = issue("second");
        assertThat(product.findActiveFamily(reconnect.getId()).id()).isEqualTo(connectionId);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
        assertThatThrownBy(() -> exchangeRefresh("refresh-first", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(reconnect.getId())).isNotNull();
    }

    @Test
    void expiredSpentDigestStillRevokesAContinuouslyRenewedFamily() {
        var grant = issue("old-spent");
        exchangeRefresh("refresh-old-spent", "fresh");
        jdbc.update("update mcp_spent_refresh set expires_at=current_timestamp - interval '40 days'");
        assertThatThrownBy(() -> exchangeRefresh("refresh-old-spent", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
    }

    @Test
    void connectionApprovedMoreThanThirtyDaysAgoCanRenewForSevenDays() {
        var grant = issue("long-lived");
        jdbc.update("update mcp_connection set connected_at=current_timestamp - interval '45 days',"
                + " approved_at=current_timestamp - interval '45 days',"
                + " expires_at=current_timestamp + interval '1 day'");
        exchangeRefresh("refresh-long-lived", "renewed");
        var refreshed = service.findByToken("renewed", OAuth2TokenType.REFRESH_TOKEN);
        assertThat(refreshed.getRefreshToken().getToken().getExpiresAt())
                .isBetween(Instant.now().plusSeconds(604790), Instant.now().plusSeconds(604810));
        assertThat(product.findActiveFamily(grant.getId()).expiresAt())
                .isEqualTo(refreshed.getRefreshToken().getToken().getExpiresAt());
    }

    @Test
    void cleanupPreservesLiveReplayEvidenceAndRemovesEndedOrphanAndPendingCredentials() {
        var live = issue("cleanup-live");
        exchangeRefresh("refresh-cleanup-live", "cleanup-current");
        jdbc.update("update mcp_spent_refresh set expires_at=current_timestamp - interval '40 days'");
        jdbc.update("update mcp_authorization_token_lookup set expires_at=current_timestamp - interval '1 day' where token_type='code'");
        var cleanup = new McpCredentialCleanupService(jdbc, product, manager);
        cleanup.cleanup(2, 20);
        assertThat(service.findById(live.getId())).isNotNull();
        assertThat(service.findByToken("code-cleanup-live", new OAuth2TokenType("code"))).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from mcp_spent_refresh", Integer.class)).isEqualTo(1);
        var reconnect = issue("cleanup-reconnect");
        cleanup.cleanup(2, 20);
        assertThat(service.findById(live.getId())).isNull();
        assertThat(service.findById(reconnect.getId())).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from mcp_spent_refresh", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("select count(*) from mcp_connection", Integer.class)).isEqualTo(1);
        product.revokeOwned(userId, product.findActiveFamily(reconnect.getId()).id());
        cleanup.cleanup(2, 20);
        assertThat(service.findById(reconnect.getId())).isNull();
        assertThat(cleanup.cleanup(2, 20)).isZero();

        var orphan = issue("orphan");
        new TransactionTemplate(manager).executeWithoutResult(status -> users.deleteById(userId));
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp where id=?", orphan.getId());
        cleanup.cleanup(2, 20);
        assertThat(service.findById(orphan.getId())).isNull();
    }

    @Test
    void cleanupExpiresCodeOnlyAndPendingConsentButPreservesLivePendingAndOtherClient() {
        var now = Instant.now();
        var pending = OAuth2Authorization.withRegisteredClient(client)
                .id(UUID.randomUUID().toString()).principalName(userId.toString())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .attribute("state", "pending-consent").build();
        service.save(pending);
        jdbc.update("insert into oauth2_authorization_consent(registered_client_id,principal_name,authorities) values (?,?,?)", client.getId(), userId.toString(), "SCOPE_reference:read");
        var cleanup = new McpCredentialCleanupService(jdbc, product, manager);
        cleanup.cleanup(1, 20);
        assertThat(service.findById(pending.getId())).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from oauth2_authorization_consent", Integer.class)).isEqualTo(1);
        jdbc.update("update mcp_authorization_token_lookup set expires_at=current_timestamp - interval '1 second'");
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp");
        jdbc.update("update oauth2_authorization_consent set mcp_cleanup_after=current_timestamp");
        cleanup.cleanup(1, 20);
        assertThat(service.findById(pending.getId())).isNull();
        assertThat(jdbc.queryForObject("select count(*) from oauth2_authorization_consent", Integer.class)).isZero();
        var codeOnly = OAuth2Authorization.withRegisteredClient(client)
                .id(UUID.randomUUID().toString()).principalName(userId.toString())
                .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                .token(new OAuth2AuthorizationCode("never-exchanged", now, now.plusSeconds(300))).build();
        service.save(codeOnly);
        assertThat(product.findActiveFamily(codeOnly.getId()).expiresAt()).isBefore(now.plusSeconds(310));
        jdbc.update("update oauth2_authorization set authorization_code_expires_at=current_timestamp - interval '1 second'");
        jdbc.update("update mcp_connection set expires_at=current_timestamp - interval '1 second'");
        jdbc.update("update mcp_authorization_token_lookup set expires_at=current_timestamp - interval '1 second'");
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp");
        jdbc.update("update oauth2_authorization_consent set mcp_cleanup_after=current_timestamp");
        cleanup.cleanup(1, 20);
        assertThat(service.findById(codeOnly.getId())).isNull();
    }

    @Test
    void nativeRefreshRejectsAfterSevenDaysWithoutRenewal() throws Exception {
        var grant = issue("idle-expiry");
        jdbc.update("update mcp_connection set expires_at=current_timestamp - interval '1 second'");
        jdbc.update("update oauth2_authorization set refresh_token_issued_at=current_timestamp - interval '8 days',"
                + " refresh_token_expires_at=current_timestamp - interval '1 second' where id=?", grant.getId());
        browserRunner().run(context -> {
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            mvc.perform(post("/oauth2/token").with(httpBasic(client.getClientId(), "fixture"))
                            .param("grant_type", "refresh_token").param("refresh_token", "refresh-idle-expiry")
                            .param("resource", "https://api.example/mcp"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_grant"));
        });
    }

    @Test
    void cleanupRechecksAfterRefreshAndReconnectAndRollsBackWithCaller() throws Exception {
        var old = issue("cleanup-race");
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp");
        var cleanup = new McpCredentialCleanupService(jdbc, product, manager);
        var started = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var refresh = executor.submit(() -> new TransactionTemplate(manager).execute(status -> {
                product.lockPair(userId, client.getId());
                started.countDown();
                try { assertThat(release.await(5, TimeUnit.SECONDS)).isTrue(); }
                catch (InterruptedException error) { throw new RuntimeException(error); }
                exchangeRefresh("refresh-cleanup-race", "cleanup-race-next");
                return true;
            }));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            var purged = executor.submit(() -> cleanup.cleanup(1, 20));
            release.countDown();
            assertThat(refresh.get(10, TimeUnit.SECONDS)).isTrue();
            purged.get(10, TimeUnit.SECONDS);
        }
        assertThat(service.findById(old.getId())).isNotNull();
        var replacement = issue("cleanup-new-family");
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(status -> {
            cleanup.cleanup(1, 20);
            throw new IllegalStateException("rollback cleanup");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(service.findById(old.getId())).isNotNull();
        cleanup.cleanup(1, 20);
        assertThat(service.findById(old.getId())).isNull();
        assertThat(product.findActiveFamily(replacement.getId())).isNotNull();
    }

    @Test
    void cleanupPreservesHistoricalLiveAccessAndOtherClientAndPurgesExpiredHashes() {
        var live = issue("access-retention");
        jdbc.update("insert into mcp_authorization_token_lookup values (?,?,?,?)",
                EncryptedMcpAuthorizationService.digest("historical-live"), "access_token",
                java.sql.Timestamp.from(Instant.now().plusSeconds(600)), live.getId());
        jdbc.update("insert into mcp_authorization_token_lookup values (?,?,?,?)",
                EncryptedMcpAuthorizationService.digest("historical-expired"), "access_token",
                java.sql.Timestamp.from(Instant.now().minusSeconds(1)), live.getId());
        jdbc.update("update oauth2_authorization set authorization_code_issued_at=current_timestamp-interval '2 days',authorization_code_expires_at=current_timestamp-interval '1 day',"
                + "refresh_token_issued_at=current_timestamp-interval '8 days',refresh_token_expires_at=current_timestamp-interval '1 day',mcp_cleanup_after=current_timestamp where id=?", live.getId());
        jdbc.update("update mcp_connection set expires_at=current_timestamp-interval '1 day'");
        var firstClient = client;
        client = RegisteredClient.from(client).id("cleanup-other").clientId("cleanup-other").clientSecret("{noop}other-fixture").build();
        new JdbcRegisteredClientRepository(jdbc).save(client);
        var other = issue("cleanup-other");
        var cleanup = new McpCredentialCleanupService(jdbc, product, manager);
        cleanup.cleanup(1, 20);
        assertThat(service.findById(live.getId())).isNotNull();
        assertThat(product.findActiveFamily(other.getId())).isNotNull();
        assertThat(jdbc.queryForObject("select count(*) from mcp_authorization_token_lookup where token_hash=?", Integer.class,
                EncryptedMcpAuthorizationService.digest("historical-expired"))).isZero();
        jdbc.update("update mcp_authorization_token_lookup set expires_at=current_timestamp-interval '1 second' where authorization_id=?", live.getId());
        cleanup.cleanup(1, 20);
        assertThat(service.findById(live.getId())).isNull();
        assertThat(product.findActiveFamily(other.getId())).isNotNull();
        client = firstClient;
    }

    @Test
    void cleanupWaitsForReconnectAndPendingConsentWritersBeforeRechecking() throws Exception {
        var old = issue("reconnect-lock");
        product.revokeOwned(userId, product.findActiveFamily(old.getId()).id());
        var cleanup = new McpCredentialCleanupService(jdbc, product, manager);
        try (var executor = Executors.newSingleThreadExecutor()) {
            var future = new java.util.concurrent.atomic.AtomicReference<Future<Integer>>();
            var replacement = new TransactionTemplate(manager).execute(status -> {
                product.lockPair(userId, client.getId());
                future.set(executor.submit(() -> cleanup.cleanup(1, 20)));
                awaitCleanupAccountLock();
                return issue("reconnect-winner");
            });
            future.get().get(10, TimeUnit.SECONDS);
            assertThat(service.findById(old.getId())).isNull();
            assertThat(product.findActiveFamily(replacement.getId())).isNotNull();
            product.revokeOwned(userId, product.findActiveFamily(replacement.getId()).id());
            cleanup.cleanup(1, 20);
            jdbc.update("insert into oauth2_authorization_consent(registered_client_id,principal_name,authorities) values (?,?,?)",
                    client.getId(), userId.toString(), "SCOPE_reference:read");
            var pending = new TransactionTemplate(manager).execute(status -> {
                product.lockPair(userId, client.getId());
                future.set(executor.submit(() -> cleanup.cleanup(1, 20)));
                awaitCleanupAccountLock();
                var authorization = OAuth2Authorization.withRegisteredClient(client)
                        .id(UUID.randomUUID().toString()).principalName(userId.toString())
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .attribute("state", "consent-winner").build();
                service.save(authorization);
                new McpExplicitConsentService(new JdbcOAuth2AuthorizationConsentService(jdbc,
                        new JdbcRegisteredClientRepository(jdbc)), product, manager)
                        .save(OAuth2AuthorizationConsent.withId(client.getId(), userId.toString())
                                .scope("reference:read").build());
                return authorization;
            });
            future.get().get(10, TimeUnit.SECONDS);
            assertThat(service.findById(pending.getId())).isNotNull();
            assertThat(jdbc.queryForObject("select count(*) from oauth2_authorization_consent", Integer.class)).isEqualTo(1);
        }
    }

    private void awaitCleanupAccountLock() {
        org.awaitility.Awaitility.await().atMost(java.time.Duration.ofSeconds(5)).until(() ->
                Boolean.TRUE.equals(jdbc.queryForObject("select exists(select 1 from pg_stat_activity "
                        + "where pid<>pg_backend_pid() and wait_event='advisory' "
                        + "and query like '%pg_advisory_xact_lock%')", Boolean.class)));
    }

    @Test
    void twoConcurrentRefreshesIssueOnceThenRevokeFamily() throws Exception {
        var grant = issue("race");
        var calls = new AtomicInteger();
        var ready = new CountDownLatch(2);
        try (var executor = Executors.newFixedThreadPool(2)) {
            Callable<Boolean> refresh =
                    () -> {
                        ready.countDown();
                        ready.await(5, TimeUnit.SECONDS);
                        try {
                            service.exchange(
                                    refreshRequest("refresh-race"),
                                    () -> {
                                        calls.incrementAndGet();
                                        rotate(grant.getId(), "winner-refresh");
                                        return UsernamePasswordAuthenticationToken.authenticated(
                                                "ok", null, List.of());
                                    });
                            return true;
                        } catch (OAuth2AuthenticationException error) {
                            return false;
                        }
                    };
            var first = executor.submit(refresh);
            var second = executor.submit(refresh);
            assertThat(List.of(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(true, false);
        }
        assertThat(calls).hasValue(1);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
    }

    @Test
    void failedProviderRollsBackRotationAndRenewableDeadlineFollowsNewRefresh() {
        var grant = issue("rollback");
        Instant deadline = product.findActiveFamily(grant.getId()).expiresAt();
        assertThatThrownBy(
                        () ->
                                service.exchange(
                                        refreshRequest("refresh-rollback"),
                                        () -> {
                                            rotate(grant.getId(), "rollback-next");
                                            throw new IllegalStateException("storage failure");
                                        }))
                .isInstanceOf(IllegalStateException.class);
        assertThat(service.findByToken("refresh-rollback", OAuth2TokenType.REFRESH_TOKEN))
                .isNotNull();
        assertThat(service.findByToken("rollback-next", OAuth2TokenType.REFRESH_TOKEN)).isNull();
        exchangeRefresh("refresh-rollback", "next");
        assertThat(product.findActiveFamily(grant.getId()).expiresAt()).isAfter(deadline);
        assertThat(
                        service.findByToken("next", OAuth2TokenType.REFRESH_TOKEN)
                                .getRefreshToken()
                                .getToken()
                                .getExpiresAt())
                .isEqualTo(product.findActiveFamily(grant.getId()).expiresAt());
    }

    @Test
    void accountBanAndPhysicalDeletionRejectGrantWithoutForeignKeyConflict() {
        var grant = issue("delete");
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        status -> users.findByIdForUpdate(userId).orElseThrow().banUser());
        assertThat(product.findActiveFamily(grant.getId())).isNull();
        assertThatThrownBy(() -> exchangeRefresh("refresh-delete", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        new TransactionTemplate(manager).executeWithoutResult(status -> users.deleteById(userId));
        assertThat(
                        jdbc.queryForObject(
                                "select count(*) from mcp_connection where user_id=?",
                                Integer.class,
                                userId))
                .isZero();
    }

    @Test
    void revokeAndRefreshShareLockAndOtherClientCannotRevokeFamily() throws Exception {
        var grant = issue("revoke-race");
        var id = product.findActiveFamily(grant.getId()).id();
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var executor = Executors.newFixedThreadPool(2)) {
            var refresh =
                    executor.submit(
                            () ->
                                    service.exchange(
                                            refreshRequest("refresh-revoke-race"),
                                            () -> {
                                                entered.countDown();
                                                try {
                                                    if (!release.await(5, TimeUnit.SECONDS))
                                                        throw new IllegalStateException("timeout");
                                                } catch (InterruptedException error) {
                                                    throw new IllegalStateException(error);
                                                }
                                                rotate(grant.getId(), "race-next");
                                                return UsernamePasswordAuthenticationToken
                                                        .authenticated("ok", null, List.of());
                                            }));
            assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
            var revoke = executor.submit(() -> product.revokeOwned(userId, id));
            assertThatThrownBy(() -> revoke.get(150, TimeUnit.MILLISECONDS))
                    .isInstanceOf(TimeoutException.class);
            release.countDown();
            refresh.get(5, TimeUnit.SECONDS);
            assertThat(revoke.get(5, TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
        }
        assertThat(product.findActiveFamily(grant.getId())).isNull();
        assertThatThrownBy(() -> exchangeRefresh("race-next", "unused"))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.revokeOwned(userId, id)).isTrue();
        assertThat(product.revokeOwned(UUID.randomUUID(), id)).isFalse();
    }

    @Test
    void codeReplayRevokesFamilyButNativeMalformedRequestDoesNot() {
        var grant = issue("code-replay");
        var principal =
                new OAuth2ClientAuthenticationToken(
                        client, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, "fixture");
        var request =
                new OAuth2AuthorizationCodeAuthenticationToken(
                        "code-code-replay", principal, "https://client.example/callback", Map.of());
        assertThatThrownBy(
                        () ->
                                service.exchange(
                                        request,
                                        () -> {
                                            throw new OAuth2AuthenticationException(
                                                    OAuth2ErrorCodes.INVALID_GRANT);
                                        }))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(grant.getId())).isNotNull();
        service.exchange(
                request,
                () -> {
                    var code = grant.getToken(OAuth2AuthorizationCode.class).getToken();
                    service.save(
                            OAuth2Authorization.from(service.findById(grant.getId()))
                                    .token(
                                            code,
                                            metadata ->
                                                    metadata.put(
                                                            OAuth2Authorization.Token
                                                                    .INVALIDATED_METADATA_NAME,
                                                            true))
                                    .build());
                    return UsernamePasswordAuthenticationToken.authenticated("ok", null, List.of());
                });
        assertThatThrownBy(
                        () ->
                                service.exchange(
                                        request,
                                        () -> {
                                            throw new AssertionError("provider must not run");
                                        }))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
    }

    @Test
    void nativeSasEndpointsIssueRotateAndRevokeAgainstActualPostgresStores() throws Exception {
        var runner = browserRunner();
        runner.run(
                context -> {
                    assertThat(context).hasNotFailed();
                    var mvc =
                            MockMvcBuilders.webAppContextSetup(context)
                                    .apply(springSecurity())
                                    .build();
                    var metadataResponse =
                            mvc.perform(get("/.well-known/oauth-authorization-server"))
                                    .andExpect(status().isOk())
                                    .andReturn();
                    var metadata =
                            new ObjectMapper()
                                    .readTree(metadataResponse.getResponse().getContentAsString());
                    assertThat(metadata.path("token_endpoint_auth_methods_supported"))
                            .containsExactlyInAnyOrder(
                                    new com.fasterxml.jackson.databind.node.TextNode(
                                            "client_secret_basic"),
                                    new com.fasterxml.jackson.databind.node.TextNode(
                                            "client_secret_post"),
                                    new com.fasterxml.jackson.databind.node.TextNode("none"));
                    assertThat(metadata.path("revocation_endpoint_auth_methods_supported"))
                            .containsExactlyInAnyOrder(
                                    new com.fasterxml.jackson.databind.node.TextNode(
                                            "client_secret_basic"),
                                    new com.fasterxml.jackson.databind.node.TextNode(
                                            "client_secret_post"),
                                    new com.fasterxml.jackson.databind.node.TextNode("none"));
                    assertThat(
                                    metadata.path("tls_client_certificate_bound_access_tokens")
                                            .asBoolean())
                            .isFalse();
                    assertThat(
                                    metadata.path("authorization_response_iss_parameter_supported")
                                            .asBoolean())
                            .isTrue();
                    for (String unsupported :
                            java.util.List.of(
                                    "introspection_endpoint",
                                    "device_authorization_endpoint",
                                    "pushed_authorization_request_endpoint",
                                    "dpop_signing_alg_values_supported")) {
                        assertThat(metadata.has(unsupported)).as(unsupported).isFalse();
                    }
                    var web =
                            refreshSessions.issueForLogin(
                                    userId,
                                    new org.springframework.mock.web.MockHttpServletRequest());
                    String verifier = "b".repeat(43);
                    String challenge =
                            Base64.getUrlEncoder()
                                    .withoutPadding()
                                    .encodeToString(
                                            java.security.MessageDigest.getInstance("SHA-256")
                                                    .digest(
                                                            verifier.getBytes(
                                                                    java.nio.charset
                                                                            .StandardCharsets
                                                                            .US_ASCII)));
                    var authorize =
                            mvc.perform(
                                            get("/oauth2/authorize")
                                                    .cookie(
                                                            new jakarta.servlet.http.Cookie(
                                                                    "refresh_token",
                                                                    web.rawToken()))
                                                    .queryParam("response_type", "code")
                                                    .queryParam("client_id", client.getClientId())
                                                    .queryParam(
                                                            "redirect_uri",
                                                            "https://client.example/callback")
                                                    .queryParam("scope", "reference:read")
                                                    .queryParam("state", "client-state")
                                                    .queryParam(
                                                            "resource", "https://api.example/mcp")
                                                    .queryParam("code_challenge", challenge)
                                                    .queryParam("code_challenge_method", "S256"))
                                    .andExpect(status().is3xxRedirection())
                                    .andReturn();
                    String code =
                            org.springframework.web.util.UriComponentsBuilder.fromUriString(
                                            authorize.getResponse().getRedirectedUrl())
                                    .build()
                                    .getQueryParams()
                                    .getFirst("code");
                    var token =
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(
                                                            httpBasic(
                                                                    client.getClientId(),
                                                                    "fixture"))
                                                    .param("grant_type", "authorization_code")
                                                    .param("code", code)
                                                    .param("code_verifier", verifier)
                                                    .param(
                                                            "redirect_uri",
                                                            "https://client.example/callback")
                                                    .param("resource", "https://api.example/mcp"))
                                    .andExpect(status().isOk())
                                    .andReturn();
                    var json =
                            new ObjectMapper().readTree(token.getResponse().getContentAsString());
                    var claims =
                            SignedJWT.parse(json.path("access_token").asText()).getJWTClaimsSet();
                    assertThat(claims.getStringClaim("connection_id")).isNotBlank();
                    assertThat(
                                    SignedJWT.parse(json.path("access_token").asText())
                                            .getHeader()
                                            .getKeyID())
                            .isEqualTo("persisted-test-kid");
                    mvc.perform(get("/oauth2/jwks"))
                            .andExpect(status().isOk())
                            .andExpect(jsonPath("$.keys.length()").value(2))
                            .andExpect(jsonPath("$.keys[0].d").doesNotExist());
                    String family = claims.getStringClaim("authorization_id");
                    assertThat(product.findActiveFamily(family)).isNotNull();
                    assertThat(service.findById(family).getRefreshToken().getToken().getExpiresAt())
                            .isBetween(Instant.now().plusSeconds(604790), Instant.now().plusSeconds(604810));
                    assertThat(claims.getExpirationTime().toInstant().getEpochSecond()
                            - claims.getIssueTime().toInstant().getEpochSecond()).isEqualTo(600);
                    jdbc.update("update mcp_connection set connected_at=current_timestamp - interval '45 days',"
                            + " approved_at=current_timestamp - interval '45 days',expires_at=current_timestamp+interval '1 day'");
                    var jwkSource = context.getBean(com.nimbusds.jose.jwk.source.JWKSource.class);
                    var processor =
                            new com.nimbusds.jwt.proc.DefaultJWTProcessor<
                                    com.nimbusds.jose.proc.SecurityContext>();
                    processor.setJWSKeySelector(
                            new com.nimbusds.jose.proc.JWSVerificationKeySelector<>(
                                    com.nimbusds.jose.JWSAlgorithm.RS256, jwkSource));
                    var jwtDecoder =
                            new org.springframework.security.oauth2.jwt.NimbusJwtDecoder(processor);
                    var decoded = jwtDecoder.decode(json.path("access_token").asText());
                    var admission =
                            new McpResourceAuthenticationConverter(
                                            product, new JdbcRegisteredClientRepository(jdbc))
                                    .convert(decoded);
                    assertThat(admission.getDetails()).isInstanceOf(McpRequestPrincipal.class);
                    assertThat(((McpRequestPrincipal) admission.getDetails()).userId())
                            .isEqualTo(userId);
                    var refresh =
                            mvc.perform(
                                            post("/oauth2/token")
                                                    .with(
                                                            httpBasic(
                                                                    client.getClientId(),
                                                                    "fixture"))
                                                    .param("grant_type", "refresh_token")
                                                    .param(
                                                            "refresh_token",
                                                            json.path("refresh_token").asText())
                                                    .param("resource", "https://api.example/mcp"))
                                    .andExpect(status().isOk())
                                    .andReturn();
                    String next =
                            new ObjectMapper()
                                    .readTree(refresh.getResponse().getContentAsString())
                                    .path("refresh_token")
                                    .asText();
                    assertThat(next).isNotEqualTo(json.path("refresh_token").asText());
                    assertThat(service.findById(family).getRefreshToken().getToken().getExpiresAt())
                            .isBetween(Instant.now().plusSeconds(604790), Instant.now().plusSeconds(604810));
                    assertThat(product.findActiveFamily(family).expiresAt())
                            .isEqualTo(service.findById(family).getRefreshToken().getToken().getExpiresAt());
                    var other =
                            RegisteredClient.withId("other-client")
                                    .clientId("other-client")
                                    .clientSecret("{noop}fixture")
                                    .clientAuthenticationMethod(
                                            ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                                    .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                                    .build();
                    new JdbcRegisteredClientRepository(jdbc).save(other);
                    mvc.perform(
                                    post("/oauth2/revoke")
                                            .with(httpBasic("other-client", "fixture"))
                                            .param("token", next))
                            .andExpect(status().isOk());
                    assertThat(product.findActiveFamily(family)).isNotNull();
                    mvc.perform(
                                    post("/oauth2/revoke")
                                            .with(httpBasic(client.getClientId(), "fixture"))
                                            .param("token", json.path("access_token").asText()))
                            .andExpect(status().isOk());
                    assertThat(product.findActiveFamily(family)).isNull();
                    mvc.perform(
                                    post("/oauth2/token")
                                            .with(httpBasic(client.getClientId(), "fixture"))
                                            .param("grant_type", "refresh_token")
                                            .param("refresh_token", next)
                                            .param("resource", "https://api.example/mcp"))
                            .andExpect(status().isBadRequest());
                });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({"true,false,false", "true,false,true", "true,true,true", "false,true,true"})
    void publicDcrPkceConsentRefreshReplayAndCrossClientIsolationUseNativePostgresFlow(boolean withRefresh, boolean createGrant, boolean createCapability) throws Exception {
        String requestedScope = createGrant ? "reference:read reference:create" : "reference:read";
        String[] grantedScopes = requestedScope.split(" ");
        var request = McpDcrRequest.parse(new ObjectMapper().readTree("""
                {"redirect_uris":["https://claude.ai/api/mcp/auth_callback"],
                 "token_endpoint_auth_method":"none", "grant_types":%s}
                """.formatted(withRefresh ? "[\"authorization_code\",\"refresh_token\"]" : "[\"authorization_code\"]")));
        var registry = new JdbcRegisteredClientRepository(jdbc);
        var registrations = new McpDcrService(jdbc, registry, manager, 100);
        var registration = registrations.register(request);
        client = registry.findByClientId((String) registration.get("client_id"));
        if (createCapability) {
            client = org.springframework.security.oauth2.server.authorization.client.RegisteredClient
                    .from(client).scope(McpScopePolicy.CREATE).build();
            registry.save(client);
        }
        var other = registry.findByClientId((String) registrations.register(request).get("client_id"));
        assertThat(registration).doesNotContainKey("client_secret");
        assertThat(client.getClientId()).isNotEqualTo(other.getClientId());
        // New registration is OFF here: existing public clients must still refresh and revoke.
        browserRunner().run(context -> {
            assertThat(context).hasNotFailed();
            var mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
            mvc.perform(get("/.well-known/oauth-authorization-server"))
                    .andExpect(jsonPath("$.registration_endpoint").doesNotExist());
            var web = refreshSessions.issueForLogin(userId, new org.springframework.mock.web.MockHttpServletRequest());
            var cookie = new jakarta.servlet.http.Cookie("refresh_token", web.rawToken());
            String verifier = "p".repeat(43);
            String challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(
                    java.security.MessageDigest.getInstance("SHA-256").digest(verifier.getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
            var authorize = mvc.perform(get("/oauth2/authorize").cookie(cookie)
                    .queryParam("response_type", "code").queryParam("client_id", client.getClientId())
                    .queryParam("redirect_uri", "https://claude.ai/api/mcp/auth_callback")
                    .queryParam("scope", requestedScope).queryParam("state", "public-state")
                    .queryParam("resource", "https://api.example/mcp")
                    .queryParam("code_challenge", challenge).queryParam("code_challenge_method", "S256"))
                    .andExpect(status().is3xxRedirection()).andReturn();
            String state = queryParameter(authorize.getResponse().getRedirectedUrl(), "state");
            assertThat(state).isNotBlank();
            var session = (org.springframework.mock.web.MockHttpSession) authorize.getRequest().getSession();
            var page = mvc.perform(get("/mcp-auth/consent").queryParam("state", state).session(session).cookie(cookie))
                    .andExpect(status().isOk()).andReturn();
            String html = page.getResponse().getContentAsString();
            assertThat(html).contains("저장된 레퍼런스 조회");
            if (createGrant) assertThat(html).contains("새 영상 분석 요청", "reference:create");
            else assertThat(html).doesNotContain("새 영상 분석 요청", "value=\"reference:create\"");
            var csrf = (org.springframework.security.web.csrf.CsrfToken) page.getRequest()
                    .getAttribute(org.springframework.security.web.csrf.CsrfToken.class.getName());
            var approval = mvc.perform(post("/oauth2/authorize").session(session).cookie(cookie)
                    .param("client_id", client.getClientId()).param("state", state)
                    .param("scope", grantedScopes).param("decision", "approve")
                    .param(csrf.getParameterName(), csrf.getToken()))
                    .andExpect(status().is3xxRedirection()).andReturn();
            String code = queryParameter(approval.getResponse().getRedirectedUrl(), "code");
            assertThat(queryParameter(approval.getResponse().getRedirectedUrl(), "iss")).isEqualTo("https://api.example");
            if (!withRefresh) {
                var pendingCode = service.findByToken(code, new OAuth2TokenType("code"));
                // Exchange late in the five-minute code window; the access lifetime starts now.
                var late = Instant.now().minusSeconds(290);
                service.save(OAuth2Authorization.from(pendingCode)
                        .token(new OAuth2AuthorizationCode(code, late, late.plusSeconds(300))).build());
                jdbc.update("update mcp_connection set expires_at=? where authorization_id=?",
                        java.sql.Timestamp.from(late.plusSeconds(300)), pendingCode.getId());
            }
            mvc.perform(publicCode(code, "wrong".repeat(10)))
                    .andExpect(status().isBadRequest());
            var token = mvc.perform(publicCode(code, verifier)).andExpect(status().isOk()).andReturn();
            var json = new ObjectMapper().readTree(token.getResponse().getContentAsString());
            assertThat(SignedJWT.parse(json.path("access_token").asText()).getJWTClaimsSet()
                    .getStringListClaim("scope")).containsExactlyInAnyOrder(grantedScopes);
            String refresh = json.path("refresh_token").asText();
            if (!withRefresh) {
                assertThat(json.has("refresh_token")).isFalse();
                var accessClaims = SignedJWT.parse(json.path("access_token").asText()).getJWTClaimsSet();
                String codeOnlyFamily = accessClaims.getStringClaim("authorization_id");
                var accessExpiry = service.findById(codeOnlyFamily).getAccessToken().getToken().getExpiresAt();
                assertThat(accessExpiry).isBetween(Instant.now().plusSeconds(590), Instant.now().plusSeconds(610));
                assertThat(product.findActiveFamily(codeOnlyFamily).expiresAt()).isEqualTo(accessExpiry);
                jdbc.update("update oauth2_authorization set authorization_code_expires_at=current_timestamp - interval '1 second' where id=?",
                        codeOnlyFamily);
                assertThat(product.findActiveFamily(codeOnlyFamily)).isNotNull();
                return;
            }
            assertThat(refresh).isNotBlank();
            var claims = SignedJWT.parse(json.path("access_token").asText()).getJWTClaimsSet();
            assertThat(claims.getAudience()).containsExactly("https://api.example/mcp");
            String family = claims.getStringClaim("authorization_id");
            mvc.perform(publicRefresh(other.getClientId(), refresh)).andExpect(status().isBadRequest());
            mvc.perform(post("/oauth2/revoke").param("client_id", other.getClientId()).param("token", refresh))
                    .andExpect(status().isOk());
            assertThat(product.findActiveFamily(family)).isNotNull();
            mvc.perform(publicRefresh(client.getClientId(), refresh).param("scope", "reference:create"))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
            if (!createGrant) {
                mvc.perform(publicRefresh(client.getClientId(), refresh)
                        .param("scope", "reference:read reference:create"))
                        .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error").value("invalid_scope"));
            }
            var rotated = mvc.perform(publicRefresh(client.getClientId(), refresh)).andExpect(status().isOk()).andReturn();
            var rotatedJson = new ObjectMapper().readTree(rotated.getResponse().getContentAsString());
            assertThat(SignedJWT.parse(rotatedJson.path("access_token").asText()).getJWTClaimsSet()
                    .getStringListClaim("scope")).containsExactlyInAnyOrder(grantedScopes);
            String next = rotatedJson.path("refresh_token").asText();
            assertThat(next).isNotBlank().isNotEqualTo(refresh);
            mvc.perform(publicRefresh(client.getClientId(), refresh)).andExpect(status().isBadRequest());
            assertThat(product.findActiveFamily(family)).isNull();
            mvc.perform(publicRefresh(client.getClientId(), next)).andExpect(status().isBadRequest());
            var toRevoke = issue("public-explicit-revoke");
            // A native issued refresh always has an access token; preserve that SAS invariant.
            service.save(OAuth2Authorization.from(toRevoke).accessToken(new OAuth2AccessToken(
                    OAuth2AccessToken.TokenType.BEARER, "public-revoke-access", Instant.now(),
                    Instant.now().plusSeconds(600), Set.of("reference:read"))).build());
            mvc.perform(post("/oauth2/revoke").param("client_id", client.getClientId())
                    .param("token", "refresh-public-explicit-revoke"))
                    .andExpect(status().isOk());
            assertThat(product.findActiveFamily(toRevoke.getId())).isNull();
            mvc.perform(publicRefresh(client.getClientId(), "refresh-public-explicit-revoke"))
                    .andExpect(status().isBadRequest());
        });
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publicCode(String code, String verifier) {
        return post("/oauth2/token").param("client_id", client.getClientId())
                .param("grant_type", "authorization_code").param("code", code).param("code_verifier", verifier)
                .param("redirect_uri", "https://claude.ai/api/mcp/auth_callback").param("resource", "https://api.example/mcp");
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder publicRefresh(String clientId, String refresh) {
        return post("/oauth2/token").param("client_id", clientId).param("grant_type", "refresh_token")
                .param("refresh_token", refresh).param("resource", "https://api.example/mcp");
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebSecurity
    static class HttpHarness {
        @Bean
        SecurityFilterChain fallback(HttpSecurity http) throws Exception {
            return http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll()).build();
        }
    }

    @Test
    void additiveMigrationPreservesExistingUserAndNewEntityPassesValidate() {
        long usersBefore = users.count();
        jdbc.execute(
                "DROP TABLE mcp_spent_refresh, mcp_authorization_token_lookup,"
                        + " oauth2_authorization_consent, oauth2_authorization, mcp_connection,"
                        + " oauth2_registered_client CASCADE");
        var schema = new ResourceDatabasePopulator(
                new FileSystemResource("../ops/database/2026-10-24-mcp-oauth.sql"));
        schema.setSeparator(ScriptUtils.EOF_STATEMENT_SEPARATOR);
        schema.execute(jdbc.getDataSource());
        assertThat(users.findById(userId)).isPresent();
        assertThat(users.count()).isEqualTo(usersBefore);
        var factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(jdbc.getDataSource());
        factory.setPackagesToScan("com.java.bukae.user.entity.auth");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.setJpaPropertyMap(
                Map.of(
                        "hibernate.hbm2ddl.auto",
                        "validate",
                        "hibernate.dialect",
                        "org.hibernate.dialect.PostgreSQLDialect",
                        "hibernate.physical_naming_strategy",
                        "org.hibernate.boot.model.naming.CamelCaseToUnderscoresNamingStrategy"));
        try {
            factory.afterPropertiesSet();
            assertThat(factory.getObject()).isNotNull();
        } finally {
            factory.destroy();
        }
    }

    @Test
    void consentStateIsNotARevocableCredential() {
        var pending =
                OAuth2Authorization.withRegisteredClient(client)
                        .id("pending-state-family")
                        .principalName(userId.toString())
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .attribute("state", "pending-consent-state")
                        .build();
        service.save(pending);
        var principal =
                new OAuth2ClientAuthenticationToken(
                        client, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, "fixture");
        var revoke =
                new OAuth2TokenRevocationAuthenticationToken(
                        "pending-consent-state", principal, null);
        assertThat(
                        service.revoke(
                                revoke,
                                () -> {
                                    throw new AssertionError(
                                            "state must not reach token revocation provider");
                                }))
                .isSameAs(revoke);
        assertThat(service.findByToken("pending-consent-state", new OAuth2TokenType("state")))
                .isNotNull();
    }

    @Test
    void consumedCodeReplayAfterCodeExpiryStillRevokesItsLiveFamily() {
        var grant = issue("expired-replay");
        var old = Instant.now().minusSeconds(600);
        service.save(
                OAuth2Authorization.from(grant)
                        .token(
                                new OAuth2AuthorizationCode(
                                        "code-expired-replay", old, old.plusSeconds(300)),
                                metadata ->
                                        metadata.put(
                                                OAuth2Authorization.Token.INVALIDATED_METADATA_NAME,
                                                true))
                        .build());
        jdbc.update("update oauth2_authorization set mcp_cleanup_after=current_timestamp where id=?", grant.getId());
        new McpCredentialCleanupService(jdbc, product, manager).cleanup(1, 20);
        var principal =
                new OAuth2ClientAuthenticationToken(
                        client, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, "fixture");
        var request =
                new OAuth2AuthorizationCodeAuthenticationToken(
                        "code-expired-replay",
                        principal,
                        "https://client.example/callback",
                        Map.of());
        assertThatThrownBy(
                        () ->
                                service.exchange(
                                        request,
                                        () -> {
                                            throw new AssertionError(
                                                    "consumed code must not reach provider");
                                        }))
                .isInstanceOf(OAuth2AuthenticationException.class);
        assertThat(product.findActiveFamily(grant.getId())).isNull();
    }

    @Test
    void controlledGoogleLoginSignedCookieConsentCsrfAndReconnectUseActualHandlersAndStores()
            throws Exception {
        client =
                RegisteredClient.from(client)
                        .clientName("<script>fixture</script>")
                        .clientSettings(
                                org.springframework.security.oauth2.server.authorization.settings
                                        .ClientSettings.builder()
                                        .requireProofKey(true)
                                        .requireAuthorizationConsent(true)
                                        .build())
                        .build();
        new JdbcRegisteredClientRepository(jdbc).save(client);
        browserRunner()
                .run(
                        context -> {
                            assertThat(context).hasNotFailed();
                            var mvc =
                                    MockMvcBuilders.webAppContextSetup(context)
                                            .apply(springSecurity())
                                            .build();
                            String verifier = "c".repeat(43);
                            String challenge =
                                    Base64.getUrlEncoder()
                                            .withoutPadding()
                                            .encodeToString(
                                                    java.security.MessageDigest.getInstance(
                                                                    "SHA-256")
                                                            .digest(
                                                                    verifier.getBytes(
                                                                            java.nio.charset
                                                                                    .StandardCharsets
                                                                                    .US_ASCII)));
                            var initial =
                                    mvc.perform(authorizeRequest(challenge))
                                            .andExpect(status().is3xxRedirection())
                                            .andReturn();
                            assertThat(initial.getResponse().getRedirectedUrl())
                                    .startsWith("/oauth2/authorization/google?mcp_flow=");
                            var session =
                                    (org.springframework.mock.web.MockHttpSession)
                                            initial.getRequest().getSession(false);
                            var flows = context.getBean(McpBrowserFlowService.class);
                            var mapper = new ObjectMapper().findAndRegisterModules();
                            var cookieRepository =
                                    new com.java.bukae.security.repository
                                            .HttpCookieOAuth2AuthorizationRequestRepository(
                                            new com.java.bukae.security.repository
                                                    .OAuth2AuthorizationRequestCookieCodec(
                                                    mapper, "fixture-cookie-signing-key"));
                            org.springframework.test.util.ReflectionTestUtils.setField(
                                    cookieRepository, "mcpBrowserFlows", flows);
                            var google =
                                    org.springframework.security.oauth2.core.endpoint
                                            .OAuth2AuthorizationRequest.authorizationCode()
                                            .authorizationUri("https://provider.fixture/authorize")
                                            .clientId("fixture-google-client")
                                            .redirectUri(
                                                    "https://api.example/login/oauth2/code/google")
                                            .state("fixture-provider-state")
                                            .build();
                            var begin =
                                    new org.springframework.mock.web.MockHttpServletRequest(
                                            "GET", "/oauth2/authorization/google");
                            begin.setSession(session);
                            begin.setParameter(
                                    "mcp_flow",
                                    flows.requireFlow(initial.getRequest()).id.toString());
                            var signed = new org.springframework.mock.web.MockHttpServletResponse();
                            cookieRepository.saveAuthorizationRequest(google, begin, signed);
                            var signedCookie = responseCookie(signed, "oauth2_auth_request");
                            var callback =
                                    new org.springframework.mock.web.MockHttpServletRequest(
                                            "GET", "/login/oauth2/code/google");
                            callback.setSession(session);
                            callback.setParameter("state", "fixture-provider-state");
                            callback.setCookies(signedCookie);
                            var callbackResponse =
                                    new org.springframework.mock.web.MockHttpServletResponse();
                            assertThat(
                                            cookieRepository.removeAuthorizationRequest(
                                                    callback, callbackResponse))
                                    .isNotNull();
                            var handler =
                                    new com.java.bukae.security.handler
                                            .OAuth2AuthenticationSuccessHandler(
                                            org.mockito.Mockito.mock(
                                                    com.java.bukae.security.jwt.JwtTokenProvider
                                                            .class),
                                            cookieRepository,
                                            refreshSessions,
                                            mapper,
                                            new com.java.bukae.security.oauth
                                                    .OAuthRedirectValidator(
                                                    List.of(
                                                            "https://frontend.fixture/oauth/finalize")));
                            org.springframework.test.util.ReflectionTestUtils.setField(
                                    handler, "mcpBrowserFlows", flows);
                            var principal =
                                    com.java.bukae.security.principal.UserPrincipal.createFromToken(
                                            userId, "fixture@example.com", List.of());
                            handler.onAuthenticationSuccess(
                                    callback,
                                    callbackResponse,
                                    UsernamePasswordAuthenticationToken.authenticated(
                                            principal, null, principal.getAuthorities()));
                            assertThat(callbackResponse.getRedirectedUrl())
                                    .isEqualTo("/mcp-auth/resume");
                            var webCookie = responseCookie(callbackResponse, "refresh_token");
                            var resume =
                                    mvc.perform(
                                                    get("/mcp-auth/resume")
                                                            .session(session)
                                                            .cookie(webCookie))
                                            .andExpect(status().is3xxRedirection())
                                            .andReturn();
                            var consentRedirect =
                                    mvc.perform(
                                                    get(java.net.URI.create(
                                                                    resume.getResponse()
                                                                            .getRedirectedUrl()))
                                                            .session(session)
                                                            .cookie(webCookie))
                                            .andExpect(status().is3xxRedirection())
                                            .andReturn();
                            String state =
                                    queryParameter(
                                            consentRedirect.getResponse().getRedirectedUrl(),
                                            "state");
                            var pending = service.findByToken(state, new OAuth2TokenType("state"));
                            assertThat(pending).as("pending consent authorization").isNotNull();
                            var captured = flows.requireFlow(consentRedirect.getRequest());
                            var storedRequest =
                                    (org.springframework.security.oauth2.core.endpoint
                                                    .OAuth2AuthorizationRequest)
                                            pending.getAttribute(
                                                    org.springframework.security.oauth2.core
                                                            .endpoint.OAuth2AuthorizationRequest
                                                            .class
                                                            .getName());
                            assertThat(
                                            storedRequest
                                                    .getAdditionalParameters()
                                                    .get(McpBrowserFlowService.REQUEST_FLOW_ID))
                                    .as("flow id survives native SAS conversion")
                                    .isEqualTo(captured.id.toString());
                            assertThat(captured.userId)
                                    .as("captured browser user")
                                    .isEqualTo(userId);
                            assertThat(pending.getPrincipalName())
                                    .as("pending authorization principal")
                                    .isEqualTo(userId.toString());
                            assertThat(storedRequest.getScopes())
                                    .as("requested scopes")
                                    .isEqualTo(captured.request.getScopes());
                            assertThat(storedRequest.getState())
                                    .as("client state")
                                    .isEqualTo(captured.request.getState());
                            var page =
                                    mvc.perform(
                                                    get("/mcp-auth/consent")
                                                            .queryParam("state", state)
                                                            .session(session)
                                                            .cookie(webCookie))
                                            .andExpect(status().isOk())
                                            .andReturn();
                            assertThat(page.getResponse().getContentAsString())
                                    .contains(
                                            "&lt;script&gt;fixture&lt;/script&gt;",
                                            "허용하고 연결",
                                            "저장된 레퍼런스 조회");
                            var csrf =
                                    (org.springframework.security.web.csrf.CsrfToken)
                                            page.getRequest()
                                                    .getAttribute(
                                                            org.springframework.security.web.csrf
                                                                    .CsrfToken.class
                                                                    .getName());
                            mvc.perform(
                                            post("/oauth2/authorize")
                                                    .session(session)
                                                    .cookie(webCookie)
                                                    .param("client_id", client.getClientId())
                                                    .param("state", state)
                                                    .param("scope", "reference:read")
                                                    .param("decision", "approve"))
                                    .andExpect(status().isForbidden());
                            assertThat(connections.count()).isZero();
                            UUID otherUserId =
                                    new TransactionTemplate(manager)
                                            .execute(
                                                    tx ->
                                                            users.saveAndFlush(
                                                                            User.builder()
                                                                                    .email(
                                                                                            UUID
                                                                                                            .randomUUID()
                                                                                                    + "@example.com")
                                                                                    .name(
                                                                                            "other-fixture")
                                                                                    .provider(
                                                                                            "test")
                                                                                    .providerId(
                                                                                            UUID.randomUUID()
                                                                                                    .toString())
                                                                                    .build())
                                                                    .getId());
                            var otherSession =
                                    refreshSessions.issueForLogin(
                                            otherUserId,
                                            new org.springframework.mock.web
                                                    .MockHttpServletRequest());
                            mvc.perform(
                                            post("/oauth2/authorize")
                                                    .session(session)
                                                    .cookie(
                                                            new jakarta.servlet.http.Cookie(
                                                                    "refresh_token",
                                                                    otherSession.rawToken()))
                                                    .param("client_id", client.getClientId())
                                                    .param("state", state)
                                                    .param("scope", "reference:read")
                                                    .param("decision", "approve")
                                                    .param(
                                                            csrf.getParameterName(),
                                                            csrf.getToken()))
                                    .andExpect(status().isForbidden());
                            assertThat(connections.count()).isZero();

                            var approval =
                                    mvc.perform(
                                                    post("/oauth2/authorize")
                                                            .session(session)
                                                            .cookie(webCookie)
                                                            .param(
                                                                    "client_id",
                                                                    client.getClientId())
                                                            .param("state", state)
                                                            .param("scope", "reference:read")
                                                            .param("decision", "approve")
                                                            .param(
                                                                    csrf.getParameterName(),
                                                                    csrf.getToken()))
                                            .andExpect(status().is3xxRedirection())
                                            .andReturn();
                            var parameters =
                                    org.springframework.web.util.UriComponentsBuilder.fromUriString(
                                                    approval.getResponse().getRedirectedUrl())
                                            .build()
                                            .getQueryParams();
                            assertThat(
                                            org.springframework.web.util.UriUtils.decode(
                                                    parameters.getFirst("iss"),
                                                    java.nio.charset.StandardCharsets.UTF_8))
                                    .isEqualTo("https://api.example");
                            assertThat(parameters.getFirst("state")).isEqualTo("client-state");
                            var family =
                                    service.findByToken(
                                                    parameters.getFirst("code"),
                                                    new OAuth2TokenType("code"))
                                            .getId();
                            var connected = product.findActiveFamily(family);
                            assertThat(connected).isNotNull();
                            assertThat(product.revokeOwned(userId, connected.id())).isTrue();
                            var reconnect =
                                    mvc.perform(
                                                    authorizeRequest(challenge)
                                                            .session(session)
                                                            .cookie(webCookie))
                                            .andExpect(status().is3xxRedirection())
                                            .andReturn();
                            assertThat(reconnect.getResponse().getRedirectedUrl())
                                    .contains("/mcp-auth/consent?");
                            assertThat(product.findActiveFamily(family)).isNull();
                            String cancelState =
                                    queryParameter(
                                            reconnect.getResponse().getRedirectedUrl(), "state");
                            var cancelPage =
                                    mvc.perform(
                                                    get("/mcp-auth/consent")
                                                            .queryParam("state", cancelState)
                                                            .session(session)
                                                            .cookie(webCookie))
                                            .andExpect(status().isOk())
                                            .andReturn();
                            var cancelCsrf =
                                    (org.springframework.security.web.csrf.CsrfToken)
                                            cancelPage
                                                    .getRequest()
                                                    .getAttribute(
                                                            org.springframework.security.web.csrf
                                                                    .CsrfToken.class
                                                                    .getName());
                            mvc.perform(
                                            post("/oauth2/authorize")
                                                    .session(session)
                                                    .cookie(webCookie)
                                                    .param("client_id", client.getClientId())
                                                    .param("state", cancelState)
                                                    .param("decision", "cancel")
                                                    .param(
                                                            cancelCsrf.getParameterName(),
                                                            cancelCsrf.getToken()))
                                    .andExpect(status().is3xxRedirection())
                                    .andExpect(
                                            org.springframework.test.web.servlet.result
                                                    .MockMvcResultMatchers.redirectedUrlPattern(
                                                    "https://client.example/callback?error=access_denied*"));
                            assertThat(product.findActiveFamily(family)).isNull();
                        });
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder
            authorizeRequest(String challenge) {
        return get("/oauth2/authorize")
                .queryParam("response_type", "code")
                .queryParam("client_id", client.getClientId())
                .queryParam("redirect_uri", "https://client.example/callback")
                .queryParam("scope", "reference:read")
                .queryParam("state", "client-state")
                .queryParam("resource", "https://api.example/mcp")
                .queryParam("code_challenge", challenge)
                .queryParam("code_challenge_method", "S256");
    }

    private String queryParameter(String location, String name) {
        String value =
                org.springframework.web.util.UriComponentsBuilder.fromUriString(location)
                        .build()
                        .getQueryParams()
                        .getFirst(name);
        return value == null
                ? null
                : org.springframework.web.util.UriUtils.decode(
                        value, java.nio.charset.StandardCharsets.UTF_8);
    }

    private jakarta.servlet.http.Cookie responseCookie(
            org.springframework.mock.web.MockHttpServletResponse response, String name) {
        String header =
                response.getHeaders("Set-Cookie").stream()
                        .filter(value -> value.startsWith(name + "="))
                        .findFirst()
                        .orElseThrow();
        return new jakarta.servlet.http.Cookie(
                name, header.substring(name.length() + 1, header.indexOf(';')));
    }

    @Test
    void
            productListUsesCurrentOwnedClientNamesScopesAndInstantAndExcludesRevokedExpiredOrBlocked() {
        var first = issue("list-first");
        var firstConnection = product.findActiveFamily(first.getId());
        var secondClient =
                RegisteredClient.withId("list-client-b")
                        .clientId("list-client-b")
                        .clientName("Fixture B")
                        .clientSecret("{noop}fixture-list-b")
                        .clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizationGrantType(AuthorizationGrantType.REFRESH_TOKEN)
                        .redirectUri("https://other.example/callback")
                        .scope("reference:read")
                        .build();
        new JdbcRegisteredClientRepository(jdbc).save(secondClient);
        var previousClient = client;
        client = secondClient;
        var second = issue("list-second");
        client = previousClient;
        var summaries = product.listActive(userId);
        assertThat(summaries).hasSize(2);
        var summary =
                summaries.stream()
                        .filter(row -> row.id().equals(firstConnection.id()))
                        .findFirst()
                        .orElseThrow();
        assertThat(summary.scopes()).containsExactly("reference:read");
        assertThat(summary.connectedAt()).isEqualTo(firstConnection.connectedAt());
        assertThat(summaries)
                .extracting(
                        com.java.bukae.user.service.auth.McpConnectionService.ConnectionSummary
                                ::clientName)
                .contains("Fixture B");
        assertThat(product.listActive(UUID.randomUUID())).isEmpty();
        product.revokeOwned(userId, firstConnection.id());
        assertThat(product.listActive(userId)).hasSize(1);
        jdbc.update(
                "update mcp_connection set expires_at=current_timestamp-interval '1 second' where"
                        + " authorization_id=?",
                second.getId());
        assertThat(product.listActive(userId)).isEmpty();
        jdbc.update(
                "update mcp_connection set expires_at=current_timestamp+interval '1 day' where"
                        + " authorization_id=?",
                second.getId());
        new TransactionTemplate(manager)
                .executeWithoutResult(
                        tx -> users.findByIdForUpdate(userId).orElseThrow().banUser());
        assertThat(product.listActive(userId)).isEmpty();
    }

    private WebApplicationContextRunner browserRunner() throws Exception {
        String signingKey =
                new RSAKeyGenerator(2048).keyID("persisted-test-kid").generate().toJSONString();
        String oldPublicKeys =
                new JWKSet(new RSAKeyGenerator(2048).keyID("old-test-kid").generate().toPublicJWK())
                        .toString();
        return new WebApplicationContextRunner()
                .withConfiguration(
                        AutoConfigurations.of(
                                SecurityAutoConfiguration.class,
                                PropertyPlaceholderAutoConfiguration.class,
                                WebMvcAutoConfiguration.class,
                                JacksonAutoConfiguration.class,
                                org.springframework.boot.autoconfigure.thymeleaf
                                        .ThymeleafAutoConfiguration.class))
                .withUserConfiguration(
                        McpAuthorizationServerConfig.class,
                                com.java.bukae.config.McpBrowserSecurityConfig.class,
                        McpConsentController.class, HttpHarness.class)
                .withBean(
                        RegisteredClientRepository.class,
                        () -> new JdbcRegisteredClientRepository(jdbc))
                .withBean(McpAuthorizationService.class, () -> service)
                .withBean(
                        com.java.bukae.user.service.auth.RefreshSessionService.class,
                        () -> refreshSessions)
                .withBean(UserRepository.class, () -> users)
                .withBean(
                        OAuth2AuthorizationConsentService.class,
                        () ->
                                new McpExplicitConsentService(
                                        new JdbcOAuth2AuthorizationConsentService(
                                                jdbc, new JdbcRegisteredClientRepository(jdbc)), product, manager))
                .withPropertyValues(
                        "app.jwt.refresh-token-expiration-ms=604800000",
                        "app.mcp.enabled=true",
                        "app.mcp.auth.enabled=true",
                        "app.mcp.auth.issuer=https://api.example",
                        "app.mcp.auth.resource=https://api.example/mcp",
                        "app.mcp.auth.signing-key-jwk=" + signingKey,
                        "app.mcp.auth.previous-public-jwks=" + oldPublicKeys,
                        "app.mcp.auth.encryption-key="
                                + Base64.getEncoder().encodeToString(new byte[32]));
    }

    private OAuth2Authorization issue(String suffix) {
        Instant now = Instant.now();
        var authorization =
                OAuth2Authorization.withRegisteredClient(client)
                        .id(UUID.randomUUID().toString())
                        .principalName(userId.toString())
                        .authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
                        .authorizedScopes(Set.of("reference:read"))
                        .token(
                                new OAuth2AuthorizationCode(
                                        "code-" + suffix, now, now.plusSeconds(300)))
                        .refreshToken(
                                new OAuth2RefreshToken(
                                        "refresh-" + suffix, now, now.plusSeconds(86400 * 7L)))
                        .build();
        service.save(authorization);
        return service.findById(authorization.getId());
    }

    private OAuth2RefreshTokenAuthenticationToken refreshRequest(String token) {
        var principal =
                new OAuth2ClientAuthenticationToken(
                        client, ClientAuthenticationMethod.CLIENT_SECRET_BASIC, "fixture");
        return new OAuth2RefreshTokenAuthenticationToken(
                token, principal, Set.of(), Map.of("resource", "https://api.example/mcp"));
    }

    private void exchangeRefresh(String old, String next) {
        service.exchange(
                refreshRequest(old),
                () -> {
                    var authorization = service.findByToken(old, OAuth2TokenType.REFRESH_TOKEN);
                    rotate(authorization.getId(), next);
                    return UsernamePasswordAuthenticationToken.authenticated("ok", null, List.of());
                });
    }

    private void rotate(String id, String next) {
        var current = service.findById(id);
        var now = Instant.now();
        service.save(
                OAuth2Authorization.from(current)
                        .refreshToken(
                                new OAuth2RefreshToken(next, now, now.plusSeconds(86400 * 7L)))
                        .build());
    }
}
