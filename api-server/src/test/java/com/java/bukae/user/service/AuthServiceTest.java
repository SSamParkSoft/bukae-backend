package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.repository.auth.RefreshTokenRepository;
import com.java.bukae.user.repository.account.UserRepository;
import com.java.bukae.user.service.auth.AuthService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * [운영 관점의 테스트 설계 의도]
 * 1. RTR(Refresh Token Rotation) 무결성: 토큰 재발급 시 기존 세션을 무효화하고 새 세션을 생성하는 과정에서 데이터
 * 레이스 컨디션이 없는지 간접 검증.
 * 2. 좀비 세션 방지: 만료된 토큰을 단순히 거부하는 것이 아니라 DB 에서 즉시 제거하여 스토리지 비대화를 막는
 * 'Self-Cleaning' 로직을 검증함.
 * 3. 계정 정지 시나리오: 토큰의 유효성과 관계없이 비즈니스 정책(유저 상태)에 따른 차단이 정상 작동하는지 확인.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private UserRepository userRepository;
    @Mock
    private RefreshTokenRepository refreshTokenRepository;

    @InjectMocks
    private AuthService authService;

    @Nested
    @DisplayName("토큰 재발급 로직 (Reissue)")
    class ReissueTokenTest {

        @Test
        @DisplayName("유효한 리프레시 토큰인 경우, 새로운 토큰 쌍을 발급하고 DB의 토큰 값을 갱신해야 한다 (RTR)")
        void reissue_shouldRotateTokens_whenValid() {
            // given
            String originalRefreshToken = "valid_refresh_token";
            UUID userId = UUID.randomUUID();

            RefreshToken storedToken = mock(RefreshToken.class);
            given(storedToken.getUserId()).willReturn(userId);
            given(storedToken.isExpired()).willReturn(false);
            given(refreshTokenRepository.findByTokenValue(originalRefreshToken)).willReturn(Optional.of(storedToken));

            User user = User.builder().id(userId).status(UserStatus.ACTIVE).email("user@test.com").build();
            given(userRepository.findById(userId)).willReturn(Optional.of(user));

            given(tokenProvider.generateAccessToken(nullable(Authentication.class))).willReturn("new_access_token");
            given(tokenProvider.generateRefreshToken(nullable(Authentication.class))).willReturn("new_refresh_token");

            // when
            TokenReissueResult response = authService.reissue(originalRefreshToken);

            // then
            assertThat(response.accessToken()).isEqualTo("new_access_token");
            assertThat(response.refreshToken()).isEqualTo("new_refresh_token");

            // [RTR 검증] 기존 엔티티를 삭제하고 새로 만드는 대신, 기존 Row를 업데이트하여 인덱스 최적화 및 DB 부하 감소 유도
            verify(storedToken).updateToken(any(String.class), any(Long.class));
        }

        @Test
        @DisplayName("입력된 토큰이 null인 경우 즉시 예외를 발생시켜 불필요한 DB 조회를 차단한다")
        void reissue_shouldThrow_whenInputInvalid() {
            // [Refactored] constant conditions 경고 해결 및 명확한 null 주입 테스트
            assertThatThrownBy(() -> authService.reissue(null))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        @Test
        @DisplayName("DB에 존재하지 않는 토큰으로 재발급 시도 시 보안 위협으로 간주하고 거절한다")
        void reissue_shouldThrow_whenTokenNotFoundInDB() {
            // given
            String unknownToken = "hijacked_token_value";
            given(refreshTokenRepository.findByTokenValue(unknownToken)).willReturn(Optional.empty());

            // when & then
            assertThatThrownBy(() -> authService.reissue(unknownToken))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        @Test
        @DisplayName("만료된 토큰이 발견되면 즉시 DB 에서 삭제하여 스토리지 비대화 및 잠재적 보안 홀을 제거해야 한다")
        void reissue_shouldRemoveAndThrow_whenTokenExpired() {
            // given
            String expiredTokenStr = "expired_token";

            RefreshToken storedToken = mock(RefreshToken.class);
            given(storedToken.isExpired()).willReturn(true);
            given(storedToken.getExpiryDate()).willReturn(LocalDateTime.now().minusDays(1)); // for logging
            given(refreshTokenRepository.findByTokenValue(expiredTokenStr)).willReturn(Optional.of(storedToken));

            // when & then
            assertThatThrownBy(() -> authService.reissue(expiredTokenStr))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.TOKEN_EXPIRED);

            // [복구 의도] 만료된 세션 데이터는 운영 장애(Disk Full, Index Scan 지연)의 원인이 되므로 즉시 제거 로직 확인
            verify(refreshTokenRepository).delete(storedToken);
        }

        @Test
        @DisplayName("계정이 BANNED 또는 INACTIVE 상태인 경우 토큰의 유효성과 관계없이 세션을 차단한다")
        void reissue_shouldThrow_whenUserInactive() {
            // given
            String tokenStr = "valid_token";
            UUID userId = UUID.randomUUID();

            RefreshToken storedToken = mock(RefreshToken.class);
            given(storedToken.getUserId()).willReturn(userId);
            given(storedToken.isExpired()).willReturn(false);
            given(refreshTokenRepository.findByTokenValue(tokenStr)).willReturn(Optional.of(storedToken));

            // 비정상 계정 상태 주입
            User inactiveUser = User.builder().id(userId).status(UserStatus.BANNED).build();
            given(userRepository.findById(userId)).willReturn(Optional.of(inactiveUser));

            // when & then
            assertThatThrownBy(() -> authService.reissue(tokenStr))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.ACCESS_DENIED);
        }
    }

    @Nested
    @DisplayName("로그아웃 로직 (Logout)")
    class LogoutTest {

        @Test
        @DisplayName("로그아웃 시 해당 유저의 모든 리프레시 토큰을 제거하여 즉시 모든 세션을 무효화해야 한다")
        void logout_shouldDeleteFromDB() {
            // given
            UUID userId = UUID.randomUUID();

            // when
            authService.logout(userId);

            // then
            // [복구 의도] 기기 분실이나 해킹 의심 시 사용자가 즉시 세션을 끊을 수 있도록 강제 삭제 로직 수행
            verify(refreshTokenRepository).deleteByUserId(userId);
        }
    }
}
