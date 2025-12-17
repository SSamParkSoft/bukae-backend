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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final JwtTokenProvider tokenProvider;
    private final UserRepository userRepository;

    /**
     * Refresh Token을 검증하여 새로운 Access Token과 Refresh Token을 발급합니다.
     */
    @Transactional
    public TokenResponse reissue(String refreshToken) {

        // 1. Refresh Token 유효성 검사 (만료 여부, 서명 확인)
        if (!tokenProvider.validateToken(refreshToken)) {
            throw new BusinessException(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        // 2. 토큰에서 유저 ID 추출
        UUID userId = tokenProvider.getUserIdFromJWT(refreshToken);

        // 3. DB 에서 최신 유저 정보 조회 (필수)
        // Refresh Token 에는 Role 정보가 없으므로, 재발급 시점에는 DB를 확인해야 안전함
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new BusinessException(ErrorCode.USER_NOT_FOUND));

        // [보안] 유저 상태 확인 (정지된 유저가 토큰 재발급 받는 것 방지)
        // User 엔티티에 getStatus()가 있다면 여기서 체크하는 것이 좋음

        if (user.getStatus() == UserStatus.BANNED) {
            throw new BusinessException(ErrorCode.ACCESS_DENIED);
        }


        // 4. 새로운 인증 객체 생성 (DB 정보 기준)
        // UserPrincipal.create()를 사용해 User 엔티티 -> Principal 변환
        UserPrincipal principal = UserPrincipal.create(user, null);
        Authentication authentication = new UsernamePasswordAuthenticationToken(
                principal, null, principal.getAuthorities()
        );

        // 5. 새로운 토큰 쌍(Access + Refresh) 생성
        String newAccessToken = tokenProvider.generateAccessToken(authentication);
        String newRefreshToken = tokenProvider.generateRefreshToken(authentication);

        log.info("🔄 [Auth] 토큰 재발급 완료 - User: {}", user.getEmail());

        return TokenResponse.of(newAccessToken, newRefreshToken);
    }
}