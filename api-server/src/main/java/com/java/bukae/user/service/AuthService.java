package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.entity.RefreshToken;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.entity.UserStatus;
import com.java.bukae.user.repository.RefreshTokenRepository;
import com.java.bukae.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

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
    private final RefreshTokenRepository refreshTokenRepository; // ✅ 추가

    @Value("${app.jwt.access-token-expiration-ms}")
    private long accessTokenExpirationMs;

    @Value("${app.jwt.refresh-token-expiration-ms}")
    private long refreshTokenExpirationMs;

    /**
     * [토큰 재발급 (Reissue) - DB 기반 RTR 적용]
     */
    @Transactional // ✅ DB 상태 변경이 일어나므로 readOnly 제거
    public TokenResponse reissue(String refreshToken) {

        // 1. [Stateless 검증] 토큰 서명 및 기본 유효성 체크
        if (refreshToken == null) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        try {
            tokenProvider.validateToken(refreshToken);
        } catch (Exception e) {
            // 구체적인 원인 로그는 validateToken 내부에서 이미 출력됨
            // 보안상 클라이언트에게는 자세한 에러를 숨기지만, 서버 로그를 위해 cause를 남김
            log.warn("🚨 [AUTH] 토큰 검증 실패 (재발급 거부): {}", e.getMessage());
            log.error("💥 [AUTH-Trace] 검증 실패 스택트레이스:", e); // [Detailed Debug] 스택트레이스 전체 출력
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // 2. [Stateful 검증] DB에 저장된 토큰인지 확인 (탈취 및 무효화 체크)
        RefreshToken savedToken = refreshTokenRepository.findByTokenValue(refreshToken)
                .orElseThrow(() -> {
                    log.warn("🚨 [AUTH] DB 조회 실패: 요청된 리프레시 토큰이 DB에 없습니다. (RTR 위반 또는 로그아웃됨)");
                    // [DEV-ONLY] 디버깅을 위해 토큰 전문 출력
                    log.info("🕵️ [Debug] 요청 토큰 값 (Client): {}", refreshToken);
                    return new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
                });

        // [DEV-ONLY] 정상 조회 시에도 비교를 위해 로그 출력
        log.info("✅ [Debug] DB 조회 성공 - 저장된 토큰: {}", savedToken.getTokenValue());
        log.info("   ㄴ 소유자 ID: {} / 만료일: {}", savedToken.getUserId(), savedToken.getExpiryDate());

        // 3. [만료 검증] DB 레벨에서의 만료 여부 확인
        if (savedToken.isExpired()) {
            java.time.LocalDateTime now = java.time.LocalDateTime.now();
            log.warn("🚨 [AUTH] DB 만료 확인: 토큰이 만료되었습니다.");
            log.warn("   ㄴ 현재 시간: {} vs 만료 시간: {} (차이: {}초)",
                    now, savedToken.getExpiryDate(),
                    java.time.Duration.between(now, savedToken.getExpiryDate()).getSeconds());

            refreshTokenRepository.delete(savedToken);
            throw new BusinessException(ErrorCode.TOKEN_EXPIRED);
        }

        // 4. [Identity] 사용자 정보 및 상태 확인
        User user = userRepository.findById(Objects.requireNonNull(savedToken.getUserId()))
                .orElseThrow(() -> {
                    log.error("🚨 [AUTH-Integrity] 토큰은 있으나 매핑된 사용자를 찾을 수 없음 (UserID: {})", savedToken.getUserId());
                    return new BusinessException(ErrorCode.USER_NOT_FOUND);
                });
        validateUserAccount(user);

        // 5. [Authentication] 신규 인증 객체 생성
        Authentication authentication = createAuthentication(user);

        // 6. [Rotation] 신규 토큰 생성 및 DB 갱신
        String newAccessToken = tokenProvider.generateAccessToken(authentication);
        String newRefreshToken = tokenProvider.generateRefreshToken(authentication);

        // ✅ 기존 토큰 행(Row)의 값을 새 값으로 업데이트 (ID는 유지)
        savedToken.updateToken(newRefreshToken, refreshTokenExpirationMs);

        log.info("✅ [AUTH] 토큰 재발급 및 RTR 갱신 완료 - User: {} ({})", user.getEmail(), user.getId());

        return TokenResponse.of(newAccessToken, accessTokenExpirationMs / 1000, newRefreshToken,
                refreshTokenExpirationMs / 1000);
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

    private void validateUserAccount(User user) {
        if (user.getStatus() != UserStatus.ACTIVE) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }
    }

    private Authentication createAuthentication(User user) {
        UserPrincipal principal = UserPrincipal.create(user, null);
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }
}