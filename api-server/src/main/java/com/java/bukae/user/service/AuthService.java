package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.entity.UserStatus;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * [인증 전담 서비스]
 * User 엔티티의 보안 설정(UUID, Role 기반)에 최적화된 토큰 재발급 로직을 수행합니다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;

    @Value("${app.auth.token.access-expiration-sec:1800}")
    private long accessExpirationSec;

    @Value("${app.auth.token.refresh-expiration-sec:604800}")
    private long refreshExpirationSec;

    /**
     * [토큰 재발급 (Reissue)]
     * RTR(Refresh Token Rotation) 정책에 따라 보안성을 유지하며 토큰을 갱신합니다.
     * * @param refreshToken 클라이언트의 리프레시 토큰
     * @return 신규 토큰 쌍 (Access, Refresh)
     */
    @Transactional(readOnly = true) // 성능 최적화를 위해 읽기 전용 트랜잭션 사용
    public TokenResponse reissue(String refreshToken) {

        // 1. [Security] 토큰 유효성 및 서명 검증 (Stateless)
        if (refreshToken == null || !tokenProvider.validateToken(refreshToken)) {
            log.warn("❌ [AUTH] 유효하지 않은 리프레시 토큰 접근 시도");
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // 2. [Identity] 토큰에서 User 식별자(UUID) 추출
        // 엔티티의 BINARY(16) PK 구조와 일치하는 UUID를 반환해야 합니다.
        UUID userId = tokenProvider.getUserIdFromJWT(refreshToken);

        // 3. [Fetch] 사용자 엔티티 조회 (Lazy Loading 권한 포함)
        // @BatchSize 설정으로 인해 roles 접근 시 최적화된 IN 쿼리가 발생할 수 있습니다.
        User user = userRepository.findById(userId)
                .orElseThrow(() -> {
                    log.error("🚨 [AUTH-CRITICAL] 토큰은 유효하나 사용자를 찾을 수 없음 - ID: {}", userId);
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });

        // 4. [Policy] 사용자 상태 검증 (ACTIVE 상태만 허용)
        // 엔티티의 UserStatus(ACTIVE, BANNED 등) 필드를 체크합니다.
        validateUserAccount(user);

        // 5. [Authentication] 새로운 인증 객체 생성
        // Lazy Loading 상태인 roles 정보를 초기화하여 SecurityContext용 Principal을 생성합니다.
        Authentication authentication = createAuthentication(user);

        // 6. [Rotation] RTR 정책 기반 신규 토큰 생성
        String newAccessToken = tokenProvider.generateAccessToken(authentication);
        String newRefreshToken = tokenProvider.generateRefreshToken(authentication);

        log.info("✅ [AUTH] 토큰 재발급 성공 - 대상: {}, 권한: {}", user.getEmail(), user.getRoles());

        return TokenResponse.of(
                newAccessToken, accessExpirationSec,
                newRefreshToken, refreshExpirationSec
        );
    }

    /**
     * 사용자 계정의 가용성(Status)을 검증합니다.
     */
    private void validateUserAccount(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            log.warn("🚫 [AUTH] 계정 상태가 활성이 아님 - User: {}, Status: {}", user.getEmail(), user.getStatus());
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    /**
     * 엔티티 정보를 기반으로 Spring Security 전용 인증 객체를 생성합니다.
     * User 엔티티의 ElementCollection(roles) 정보를 연동합니다.
     */
    private Authentication createAuthentication(User user) {
        // UserPrincipal 내부에서 user.getRoles()를 호출하여 GrantedAuthority로 변환하는 로직이 필요합니다.
        UserPrincipal principal = UserPrincipal.create(user, null);

        return new UsernamePasswordAuthenticationToken(
                principal,
                null,
                principal.getAuthorities()
        );
    }
}