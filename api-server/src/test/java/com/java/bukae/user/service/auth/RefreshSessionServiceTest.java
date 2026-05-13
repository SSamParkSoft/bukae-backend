package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class RefreshSessionServiceTest {

    private static final long REFRESH_TTL_MS = 604_800_000L;

    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @Mock
    private HttpServletRequest request;

    private RefreshTokenHasher refreshTokenHasher;
    private RefreshSessionService refreshSessionService;

    @BeforeEach
    void setUp() {
        refreshTokenHasher = new RefreshTokenHasher("test-pepper");
        refreshSessionService = new RefreshSessionService(refreshTokenHasher, refreshTokenRepository);
        ReflectionTestUtils.setField(refreshSessionService, "refreshTokenExpirationMs", REFRESH_TTL_MS);
    }

    @Test
    void issueForLogin_shouldRevokeOldSessionsAndStoreOnlyTokenHash() {
        UUID userId = UUID.randomUUID();
        given(request.getHeader("User-Agent")).willReturn("Chrome");
        given(request.getHeader("X-Forwarded-For")).willReturn("203.0.113.10, 10.0.0.2");
        given(refreshTokenRepository.save(any(RefreshToken.class))).willAnswer(invocation -> {
            RefreshToken token = invocation.getArgument(0);
            ReflectionTestUtils.setField(token, "id", 10L);
            return token;
        });

        RefreshSessionService.IssuedRefreshToken issued = refreshSessionService.issueForLogin(userId, request);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).revokeAllByUserId(any(UUID.class), any(LocalDateTime.class));
        verify(refreshTokenRepository).save(captor.capture());

        RefreshToken saved = captor.getValue();
        assertThat(issued.rawToken()).isNotBlank();
        assertThat(issued.expiresInSeconds()).isEqualTo(604_800L);
        assertThat(saved.getUserId()).isEqualTo(userId);
        assertThat(saved.getTokenHash()).isEqualTo(refreshTokenHasher.hash(issued.rawToken()));
        assertThat(saved.getTokenHash()).doesNotContain(issued.rawToken());
        assertThat(saved.getUserAgentHash()).isEqualTo(refreshTokenHasher.hash("Chrome"));
        assertThat(saved.getIpHash()).isEqualTo(refreshTokenHasher.hash("203.0.113.10"));
    }

    @Test
    void requireActiveForRotation_shouldRejectBlankBeforeRepositoryLookup() {
        assertThatThrownBy(() -> refreshSessionService.requireActiveForRotation(" "))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));

        verifyNoInteractions(refreshTokenRepository);
    }

    @Test
    void requireActiveForRotation_shouldMarkActiveTokenAsUsed() {
        RefreshToken token = activeToken("raw-token");
        given(refreshTokenRepository.findByTokenHashForUpdate(refreshTokenHasher.hash("raw-token")))
                .willReturn(Optional.of(token));

        RefreshToken result = refreshSessionService.requireActiveForRotation("raw-token");

        assertThat(result).isSameAs(token);
        assertThat(token.getLastUsedAt()).isNotNull();
    }

    @Test
    void requireActiveForRotation_shouldRevokeFamilyWhenRotatedTokenIsReused() {
        UUID familyId = UUID.randomUUID();
        RefreshToken token = RefreshToken.issue(
                UUID.randomUUID(),
                refreshTokenHasher.hash("reused-token"),
                familyId,
                LocalDateTime.now().plusDays(1),
                null,
                null);
        token.markRotated(99L);
        given(refreshTokenRepository.findByTokenHashForUpdate(refreshTokenHasher.hash("reused-token")))
                .willReturn(Optional.of(token));

        assertThatThrownBy(() -> refreshSessionService.requireActiveForRotation("reused-token"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN));

        verify(refreshTokenRepository).revokeFamily(any(UUID.class), any(LocalDateTime.class));
    }

    @Test
    void requireActiveForRotation_shouldRevokeExpiredTokenAndReturnExpiredError() {
        RefreshToken token = RefreshToken.issue(
                UUID.randomUUID(),
                refreshTokenHasher.hash("expired-token"),
                UUID.randomUUID(),
                LocalDateTime.now().minusSeconds(1),
                null,
                null);
        given(refreshTokenRepository.findByTokenHashForUpdate(refreshTokenHasher.hash("expired-token")))
                .willReturn(Optional.of(token));

        assertThatThrownBy(() -> refreshSessionService.requireActiveForRotation("expired-token"))
                .isInstanceOfSatisfying(BusinessException.class,
                        ex -> assertThat(ex.getErrorCode()).isEqualTo(ErrorCode.TOKEN_EXPIRED));

        assertThat(token.getRevokedAt()).isNotNull();
    }

    @Test
    void rotate_shouldIssueReplacementInSameFamilyAndConsumeOldToken() {
        RefreshToken existingToken = activeToken("old-token");
        given(refreshTokenRepository.save(any(RefreshToken.class))).willAnswer(invocation -> {
            RefreshToken token = invocation.getArgument(0);
            ReflectionTestUtils.setField(token, "id", 42L);
            return token;
        });

        RefreshSessionService.IssuedRefreshToken issued = refreshSessionService.rotate(existingToken, request);

        ArgumentCaptor<RefreshToken> captor = ArgumentCaptor.forClass(RefreshToken.class);
        verify(refreshTokenRepository).save(captor.capture());

        RefreshToken replacement = captor.getValue();
        assertThat(replacement.getUserId()).isEqualTo(existingToken.getUserId());
        assertThat(replacement.getFamilyId()).isEqualTo(existingToken.getFamilyId());
        assertThat(replacement.getTokenHash()).isEqualTo(refreshTokenHasher.hash(issued.rawToken()));
        assertThat(existingToken.getRotatedAt()).isNotNull();
        assertThat(existingToken.getReplacedByTokenId()).isEqualTo(42L);
    }

    private RefreshToken activeToken(String rawToken) {
        return RefreshToken.issue(
                UUID.randomUUID(),
                refreshTokenHasher.hash(rawToken),
                UUID.randomUUID(),
                LocalDateTime.now().plusDays(1),
                null,
                null);
    }
}
