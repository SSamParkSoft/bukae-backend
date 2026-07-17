package com.java.bukae.user.service.auth;

import com.java.bukae.config.JpaConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.RefreshTokenTerminalException;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import com.java.bukae.user.service.auth.AuthService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.LocalDateTime;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

@Tag("postgres")
@DataJpaTest
@ActiveProfiles("test")
@Testcontainers(disabledWithoutDocker = true)
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({JpaConfig.class, AccountLifecycleFence.class, RefreshTokenHasher.class,
        RefreshSessionService.class, AuthService.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Timeout(value = 30, unit = TimeUnit.SECONDS)
class RefreshSessionRotationPostgresTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:17-alpine");

    @DynamicPropertySource
    static void registerPostgresProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("spring.datasource.driver-class-name", POSTGRES::getDriverClassName);
        registry.add("spring.jpa.database-platform", () -> "org.hibernate.dialect.PostgreSQLDialect");
        registry.add("spring.jpa.hibernate.ddl-auto", () -> "create");
        registry.add("spring.flyway.enabled", () -> "false");
    }

    @Autowired private AuthService authService;
    @Autowired private RefreshSessionService refreshSessionService;
    @Autowired private RefreshTokenHasher refreshTokenHasher;
    @Autowired private RefreshTokenRepository refreshTokenRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private EntityManager entityManager;
    @Autowired private JdbcTemplate jdbcTemplate;

    @MockitoBean private JwtTokenProvider tokenProvider;

    @AfterEach
    void removeFailureTrigger() {
        jdbcTemplate.execute("DROP TRIGGER IF EXISTS fail_refresh_replacement ON refresh_tokens");
        jdbcTemplate.execute("DROP FUNCTION IF EXISTS fail_refresh_replacement()");
    }

    @Test
    void reusedToken_commitsFamilyRevocationAfterTerminalFailure() {
        User user = seedUser("reuse");
        RefreshSessionService.IssuedRefreshToken original = issue(user.getId());
        given(tokenProvider.generateAccessToken(any())).willReturn("access-token");

        TokenReissueResult replacement = authService.reissue(original.rawToken(), null);
        assertThat(replacement.refreshToken()).isNotBlank();
        RefreshToken consumedBeforeReuse = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(original.rawToken())).orElseThrow());
        RefreshToken replacementBeforeReuse = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(replacement.refreshToken())).orElseThrow());
        assertThat(consumedBeforeReuse.getRotatedAt()).isNotNull();
        assertThat(replacementBeforeReuse.getRevokedAt()).isNull();

        assertThatThrownBy(() -> authService.reissue(original.rawToken(), null))
                .isInstanceOf(RefreshTokenTerminalException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);

        RefreshToken consumed = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(original.rawToken())).orElseThrow());
        RefreshToken replacementToken = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(replacement.refreshToken())).orElseThrow());
        assertThat(consumed.getRevokedAt()).isNotNull();
        assertThat(replacementToken.getRevokedAt()).isNotNull();
        assertThat(read(() -> refreshTokenRepository.findAllByFamilyId(consumed.getFamilyId()))).hasSize(2);
    }

    @Test
    void expiredToken_commitsRevocationAfterTerminalFailure() {
        User user = seedUser("expired");
        RefreshSessionService.IssuedRefreshToken issued = issue(user.getId());
        jdbcTemplate.update("UPDATE refresh_tokens SET expires_at = ? WHERE token_hash = ?",
                LocalDateTime.now().minusMinutes(1), refreshTokenHasher.hash(issued.rawToken()));

        assertThatThrownBy(() -> authService.reissue(issued.rawToken(), null))
                .isInstanceOf(RefreshTokenTerminalException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.TOKEN_EXPIRED);

        RefreshToken expired = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(issued.rawToken())).orElseThrow());
        assertThat(expired.getRevokedAt()).isNotNull();
    }

    @Test
    void inactiveUser_failsBeforeTokenMutation() {
        User user = seedUser("inactive");
        RefreshSessionService.IssuedRefreshToken issued = issue(user.getId());
        RefreshToken before = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(issued.rawToken())).orElseThrow());
        UUID userId = user.getId();
        tx(() -> {
            User locked = userRepository.findByIdForUpdate(userId).orElseThrow();
            locked.banUser();
            entityManager.flush();
            return null;
        });

        assertThatThrownBy(() -> authService.reissue(issued.rawToken(), null))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.ACCESS_DENIED));

        RefreshToken after = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(issued.rawToken())).orElseThrow());
        assertThat(after.getLastUsedAt()).isEqualTo(before.getLastUsedAt());
        assertThat(after.getRevokedAt()).isNull();
        assertThat(after.getRotatedAt()).isNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, userId)).isEqualTo(1L);
    }

    @Test
    void replacementInsertFailure_rollsBackConsumedTokenMutation() {
        User user = seedUser("runtime-failure");
        RefreshSessionService.IssuedRefreshToken issued = issue(user.getId());
        RefreshToken before = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(issued.rawToken())).orElseThrow());
        installReplacementFailureTrigger();
        given(tokenProvider.generateAccessToken(any())).willReturn("access-token");

        assertThatThrownBy(() -> authService.reissue(issued.rawToken(), null))
                .isInstanceOf(RuntimeException.class);

        RefreshToken after = read(() -> refreshTokenRepository
                .findByTokenHash(refreshTokenHasher.hash(issued.rawToken())).orElseThrow());
        assertThat(after.getLastUsedAt()).isEqualTo(before.getLastUsedAt());
        assertThat(after.getRotatedAt()).isNull();
        assertThat(after.getReplacedByTokenId()).isNull();
        assertThat(after.getRevokedAt()).isNull();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT count(*) FROM refresh_tokens WHERE user_id = ?", Long.class, user.getId())).isEqualTo(1L);
    }

    private User seedUser(String label) {
        return tx(() -> userRepository.save(User.builder()
                .email("refresh-" + label + "-" + UUID.randomUUID() + "@test.local")
                .name("Refresh Test")
                .provider("google")
                .providerId("refresh-" + UUID.randomUUID())
                .build()));
    }

    private RefreshSessionService.IssuedRefreshToken issue(UUID userId) {
        return tx(() -> refreshSessionService.issueForLogin(userId, null));
    }

    private void installReplacementFailureTrigger() {
        jdbcTemplate.execute("""
                CREATE OR REPLACE FUNCTION fail_refresh_replacement() RETURNS trigger
                LANGUAGE plpgsql AS $$
                BEGIN
                    RAISE EXCEPTION 'forced refresh replacement failure';
                END;
                $$
                """);
        jdbcTemplate.execute("""
                CREATE TRIGGER fail_refresh_replacement
                BEFORE INSERT ON refresh_tokens
                FOR EACH ROW EXECUTE FUNCTION fail_refresh_replacement()
                """);
    }

    private <T> T tx(Supplier<T> callback) {
        return new TransactionTemplate(transactionManager).execute(status -> callback.get());
    }

    private <T> T read(Supplier<T> callback) {
        return tx(callback);
    }
}
