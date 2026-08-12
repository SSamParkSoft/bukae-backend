package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.RefreshTokenTerminalException;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * [인증 서비스]
 * <p>
 * 토큰 발급/재발급(Refresh), 로그아웃 등 인증 관련 비즈니스 로직을 처리합니다.
 * </p>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final JwtTokenProvider tokenProvider;
    private final RefreshSessionService refreshSessionService;
    private final AccountLifecycleFence lifecycleFence;

    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    /**
     * [토큰 재발급 (Reissue) - RTR 정책 적용]
     * <p>
     * 리프레시 토큰을 검증하고 새로운 Access/Refresh 토큰 쌍을 발급합니다.
     * RTR(Refresh Token Rotation) 정책에 따라 사용된 리프레시 토큰은 즉시 폐기 및 교체됩니다.
     * </p>
     * 
     * @param refreshToken 클라이언트로부터 전달받은 리프레시 토큰 (Raw String)
     * @return TokenReissueResult (신규 AccessToken, RefreshToken 포함)
     * @throws BusinessException 유효하지 않거나 만료된 토큰인 경우
     */
    @Transactional(noRollbackFor = RefreshTokenTerminalException.class)
    public TokenReissueResult reissue(String refreshToken, HttpServletRequest request) {
        UUID userId = refreshSessionService.resolveUserId(refreshToken)
                .orElseThrow(() -> new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN));
        User user = lifecycleFence.lockActive(userId);
        RefreshToken savedToken = refreshSessionService.requireActiveForRotation(refreshToken);
        if (!userId.equals(savedToken.getUserId())) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        return rotateTokens(user, savedToken, request);
    }

    /**
     * [로그아웃 - DB 토큰 폐기]
     * 
     * @param userId 사용자 식별자
     */
    @Transactional
    public void logout(UUID userId) {
        refreshSessionService.revokeAllForUser(userId);
        log.info("[AUTH] 리프레시 세션 무효화 완료 - UserID: {}", userId);
    }

    @Transactional
    public TokenReissueResult issueLoginTokens(User user, HttpServletRequest request) {
        Authentication authentication = createAuthentication(user);
        RefreshSessionService.IssuedRefreshToken issuedRefreshToken = refreshSessionService.issueForLogin(
                user.getId(), request);
        String accessToken = tokenProvider.generateAccessToken(authentication);

        return TokenReissueResult.of(
                accessToken,
                accessTokenExpirationMs / 1000,
                issuedRefreshToken.rawToken(),
                issuedRefreshToken.expiresInSeconds());
    }

    private Authentication createAuthentication(User user) {
        UserPrincipal principal = UserPrincipal.create(user, null);
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    // =========================================================================
    // Private Helper Methods (Reissue & Validation)
    // =========================================================================

    /**
     * [토큰 교체 (Rotation)]
     * RTR 정책에 따라 기존 토큰을 소비 처리하고 새 토큰을 발급합니다.
     */
    private TokenReissueResult rotateTokens(User user, RefreshToken existingToken, HttpServletRequest request) {
        // 1. 인증 객체 생성
        Authentication authentication = createAuthentication(user);

        RefreshSessionService.IssuedRefreshToken issuedRefreshToken = refreshSessionService.rotate(existingToken, request);
        String newAccessToken = tokenProvider.generateAccessToken(authentication);

        log.info("[AUTH] 토큰 재발급 완료 - User: {}", user.getEmail());

        return TokenReissueResult.of(
                newAccessToken,
                accessTokenExpirationMs / 1000,
                issuedRefreshToken.rawToken(),
                issuedRefreshToken.expiresInSeconds());
    }
}
