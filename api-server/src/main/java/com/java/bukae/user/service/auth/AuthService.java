package com.java.bukae.user.service.auth;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.repository.account.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Objects;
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
    private final UserRepository userRepository;
    private final RefreshTokenRepository refreshTokenRepository;

    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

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
    @Transactional
    public TokenReissueResult reissue(String refreshToken) {
        // 1. [Stateless] 토큰 자체의 서명 및 구조 유효성 검증
        validateTokenStateless(refreshToken);

        // 2. [Stateful] DB 조회 및 검증 (존재 여부, 만료 여부)
        RefreshToken savedToken = findAndValidateSavedToken(refreshToken);

        // 3. [Identity] 사용자 조회 및 계정 상태 검증
        User user = findUserAndValidateState(savedToken.getUserId());

        // 4. [Rotation] 신규 토큰 발급 및 교체 (RTR)
        return rotateTokens(user, savedToken);
    }

    /**
     * [로그아웃 - DB 토큰 폐기]
     * 
     * @param userId 사용자 식별자
     */
    @Transactional
    public void logout(UUID userId) {
        refreshTokenRepository.deleteByUserId(userId);
        log.info("🗑️ [AUTH] DB 리프레시 토큰 삭제 완료 - UserID: {}", userId);
    }

    private Authentication createAuthentication(User user) {
        UserPrincipal principal = UserPrincipal.create(user, null);
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }

    // =========================================================================
    // Private Helper Methods (Reissue & Validation)
    // =========================================================================

    /**
     * [토큰 서명 검증]
     * JWT 자체의 위변조 여부 및 만료 여부를 1차적으로 확인합니다.
     */
    private void validateTokenStateless(String refreshToken) {
        if (refreshToken == null) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
        try {
            tokenProvider.validateToken(refreshToken);
        } catch (Exception e) {
            log.warn("🚨 [AUTH] 토큰 서명 검증 실패: {}", e.getMessage());
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }
    }

    /**
     * [DB 토큰 조회 및 검증]
     * DB에 저장된 토큰인지(RTR) 확인하고, 만료 여부를 검사합니다.
     */
    private RefreshToken findAndValidateSavedToken(String refreshToken) {
        // 1. DB 존재 확인
        RefreshToken savedToken = refreshTokenRepository.findByTokenValue(refreshToken)
                .orElseThrow(() -> {
                    log.warn("🚨 [AUTH] 리프레시 토큰 불일치 (RTR 위반 의심) - 요청 토큰이 DB에 없음");
                    return new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
                });

        // 2. 만료 시간 확인
        if (savedToken.isExpired()) {
            LocalDateTime now = LocalDateTime.now();
            long diff = Duration.between(now, savedToken.getExpiryDate()).getSeconds();
            log.info("ℹ️ [AUTH] 토큰 만료됨 (만료일: {}, 경과: {}초) - 삭제 처리", savedToken.getExpiryDate(), diff);

            refreshTokenRepository.delete(savedToken);
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }

        return savedToken;
    }

    /**
     * [사용자 조회 및 상태 검증]
     * 토큰 소유자를 조회하고, 휴면/정지 상태인지 확인합니다.
     */
    private User findUserAndValidateState(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.error("🚨 [AUTH] 데이터 무결성 오류: 토큰 소유자(ID: {})가 존재하지 않음", userId);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });

        if (user.getStatus() != UserStatus.ACTIVE) {
            log.warn("🚫 [AUTH] 비활성 사용자 접근 시도: {} (Status: {})", user.getEmail(), user.getStatus());
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }

        return user;
    }

    /**
     * [토큰 교체 (Rotation)]
     * RTR 정책에 따라 기존 토큰을 무효화(값 교체)하고 새 토큰을 발급합니다.
     */
    private TokenReissueResult rotateTokens(User user, RefreshToken existingToken) {
        // 1. 인증 객체 생성
        Authentication authentication = createAuthentication(user);

        // 2. 새 토큰 생성
        String newAccessToken = tokenProvider.generateAccessToken(authentication);
        String newRefreshToken = tokenProvider.generateRefreshToken(authentication);

        // 3. DB 업데이트 (Rotation) - 기존 레코드 재활용
        existingToken.updateToken(newRefreshToken, refreshTokenExpirationMs);

        log.info("✅ [AUTH] 토큰 재발급 완료 - User: {}", user.getEmail());

        return TokenReissueResult.of(
                newAccessToken,
                accessTokenExpirationMs / 1000,
                newRefreshToken,
                refreshTokenExpirationMs / 1000);
    }
}
