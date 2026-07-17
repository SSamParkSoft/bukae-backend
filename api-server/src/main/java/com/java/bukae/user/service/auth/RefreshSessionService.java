package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.RefreshTokenTerminalException;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class RefreshSessionService {

    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final RefreshTokenHasher refreshTokenHasher;
    private final RefreshTokenRepository refreshTokenRepository;
    private final AccountLifecycleFence lifecycleFence;

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

    @Transactional
    public IssuedRefreshToken issueForLogin(UUID userId, HttpServletRequest request) {
        lifecycleFence.lockActive(userId);
        // Keep one active browser session per account, matching the previous upsert-by-user behavior.
        refreshTokenRepository.revokeAllByUserId(userId, LocalDateTime.now());
        return issueNewToken(userId, UUID.randomUUID(), request);
    }

    @Transactional(noRollbackFor = RefreshTokenTerminalException.class)
    public RefreshToken requireActiveForRotation(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        RefreshToken token = refreshTokenRepository.findByTokenHashForUpdate(hash(rawRefreshToken))
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));

        if (token.wasConsumed()) {
            // A rotated refresh token being presented again is treated as possible theft.
            // Revoke the whole token family so the attacker and legitimate browser both lose this session.
            refreshTokenRepository.revokeFamily(token.getFamilyId(), LocalDateTime.now());
            log.warn("[AUTH] Refresh token reuse detected - userId={}, familyId={}", token.getUserId(), token.getFamilyId());
            throw new RefreshTokenTerminalException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        if (token.isExpired()) {
            token.revoke();
            throw new RefreshTokenTerminalException(ErrorCode.TOKEN_EXPIRED);
        }

        token.markUsed();
        return token;
    }

    @Transactional(readOnly = true)
    public Optional<UUID> findActiveUserId(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return Optional.empty();
        }

        return refreshTokenRepository.findByTokenHash(hash(rawRefreshToken))
                .filter(RefreshToken::isActive)
                .map(RefreshToken::getUserId);
    }

    @Transactional(readOnly = true)
    public Optional<UUID> resolveUserId(String rawRefreshToken) {
        if (!StringUtils.hasText(rawRefreshToken)) {
            return Optional.empty();
        }
        return refreshTokenRepository.findByTokenHash(hash(rawRefreshToken))
                .map(RefreshToken::getUserId);
    }

    @Transactional
    public IssuedRefreshToken rotate(RefreshToken existingToken, HttpServletRequest request) {
        IssuedRefreshToken issuedToken = issueNewToken(existingToken.getUserId(), existingToken.getFamilyId(), request);
        existingToken.markRotated(issuedToken.entityId());
        return issuedToken;
    }

    @Transactional
    public void revokeAllForUser(UUID userId) {
        refreshTokenRepository.revokeAllByUserId(userId, LocalDateTime.now());
    }

    private IssuedRefreshToken issueNewToken(UUID userId, UUID familyId, HttpServletRequest request) {
        String rawToken = generateOpaqueToken();
        RefreshToken entity = RefreshToken.issue(
                userId,
                hash(rawToken),
                familyId,
                LocalDateTime.now().plusNanos(refreshTokenExpirationMs * 1_000_000L),
                hashNullable(request == null ? null : request.getHeader("User-Agent")),
                hashNullable(resolveClientIp(request)));
        RefreshToken saved = refreshTokenRepository.save(entity);
        return new IssuedRefreshToken(rawToken, refreshTokenExpirationMs / 1000, saved.getId());
    }

    private String hash(String rawToken) {
        return refreshTokenHasher.hash(rawToken);
    }

    private String hashNullable(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return refreshTokenHasher.hash(value);
    }

    private String generateOpaqueToken() {
        byte[] randomBytes = new byte[64];
        SECURE_RANDOM.nextBytes(randomBytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(randomBytes);
    }

    private String resolveClientIp(HttpServletRequest request) {
        if (request == null) {
            return null;
        }
        return request.getRemoteAddr();
    }

    public record IssuedRefreshToken(String rawToken, long expiresInSeconds, Long entityId) {
    }
}
