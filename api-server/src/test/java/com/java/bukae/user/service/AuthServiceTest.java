package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.entity.RefreshToken;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.entity.UserStatus;
import com.java.bukae.user.repository.RefreshTokenRepository;
import com.java.bukae.user.repository.UserRepository;
import org.junit.jupiter.api.DisplayName;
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
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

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

    @Test
    @DisplayName("정상적인 리프레시 토큰으로 재발급(Rotation)에 성공한다")
    void reissue_shouldRotateTokens_whenValid() {
        // given
        String validRefreshToken = "valid_refresh_token";
        UUID userId = UUID.randomUUID();

        // Mock DB Token (Not Expired)
        RefreshToken storedToken = mock(RefreshToken.class);
        given(storedToken.getUserId()).willReturn(userId);
        given(storedToken.isExpired()).willReturn(false);
        given(refreshTokenRepository.findByTokenValue(validRefreshToken)).willReturn(Optional.of(storedToken));

        // Mock User (Active)
        User user = User.builder().id(userId).status(UserStatus.ACTIVE).email("user@test.com").build();
        given(userRepository.findById(userId)).willReturn(Optional.of(user));

        // Mock Token Generation
        given(tokenProvider.generateAccessToken(any())).willReturn("new_access_token");
        given(tokenProvider.generateRefreshToken(any())).willReturn("new_refresh_token");

        // when
        TokenResponse response = authService.reissue(validRefreshToken);

        // then
        assertThat(response.accessToken()).isEqualTo("new_access_token");
        assertThat(response.refreshToken()).isEqualTo("new_refresh_token");

        // Verify: DB Token Updated (RTR)
        verify(storedToken).updateToken(any(), any(Long.class));
        verify(tokenProvider).validateToken(validRefreshToken);
    }

    @Test
    @DisplayName("DB에 없는 리프레시 토큰(탈취 의심)은 예외를 던진다")
    void reissue_shouldThrow_whenTokenNotFoundInDB() {
        // given
        String unknownToken = "hacked_token";
        given(refreshTokenRepository.findByTokenValue(unknownToken)).willReturn(Optional.empty());

        // when & then
        assertThatThrownBy(() -> authService.reissue(unknownToken))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
    }

    @Test
    @DisplayName("정지된(INACTIVE) 사용자는 토큰 재발급이 차단된다")
    void reissue_shouldThrow_whenUserInactive() {
        // given
        String tokenStr = "token";
        UUID userId = UUID.randomUUID();

        RefreshToken storedToken = mock(RefreshToken.class);
        given(storedToken.getUserId()).willReturn(userId);
        given(refreshTokenRepository.findByTokenValue(tokenStr)).willReturn(Optional.of(storedToken));

        User inactiveUser = User.builder().id(userId).status(UserStatus.BANNED).build(); // 정지 유저
        given(userRepository.findById(userId)).willReturn(Optional.of(inactiveUser));

        // when & then
        assertThatThrownBy(() -> authService.reissue(tokenStr))
                .isInstanceOf(BusinessException.class)
                .extracting("errorCode")
                .isEqualTo(ErrorCode.ACCESS_DENIED);
    }

    @Test
    @DisplayName("로그아웃 시 DB에서 리프레시 토큰을 강제 삭제한다")
    void logout_shouldDeleteFromDB() {
        // given
        UUID userId = UUID.randomUUID();

        // when
        authService.logout(userId);

        // then
        verify(refreshTokenRepository).deleteByUserId(userId);
    }
}
