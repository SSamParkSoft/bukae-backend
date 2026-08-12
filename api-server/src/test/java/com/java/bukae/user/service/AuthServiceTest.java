package com.java.bukae.user.service;

import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.exception.RefreshTokenTerminalException;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.entity.account.UserStatus;
import com.java.bukae.user.entity.auth.RefreshToken;
import com.java.bukae.user.service.auth.AuthService;
import com.java.bukae.user.service.auth.RefreshSessionService;
import com.java.bukae.user.service.account.AccountLifecycleFence;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.core.Authentication;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.inOrder;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private JwtTokenProvider tokenProvider;
    @Mock
    private RefreshSessionService refreshSessionService;
    @Mock
    private AccountLifecycleFence lifecycleFence;

    @InjectMocks
    private AuthService authService;

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(authService, "accessTokenExpirationMs", 1_800_000L);
    }

    @Nested
    @DisplayName("로그인 토큰 발급 로직 (Test Login)")
    class LoginTokenTest {

        @Test
        void issueLoginTokens_shouldReuseRefreshSessionAndExistingJwtResponse() {
            UUID userId = UUID.randomUUID();
            User user = User.builder()
                    .id(userId)
                    .email("test@example.com")
                    .name("Test User")
                    .status(UserStatus.ACTIVE)
                    .build();
            given(refreshSessionService.issueForLogin(userId, null))
                    .willReturn(new RefreshSessionService.IssuedRefreshToken("refresh", 604800L, 1L));
            given(tokenProvider.generateAccessToken(nullable(Authentication.class))).willReturn("access");

            TokenReissueResult result = authService.issueLoginTokens(user, null);

            assertThat(result.accessToken()).isEqualTo("access");
            assertThat(result.accessExpiresIn()).isEqualTo(1800L);
            assertThat(result.refreshToken()).isEqualTo("refresh");
            assertThat(result.refreshExpiresIn()).isEqualTo(604800L);
            verify(refreshSessionService).issueForLogin(userId, null);
            verify(tokenProvider).generateAccessToken(nullable(Authentication.class));
        }
    }

    @Nested
    @DisplayName("토큰 재발급 로직 (Reissue)")
    class ReissueTokenTest {

        @Test
        @DisplayName("유효한 리프레시 토큰인 경우 access token과 회전된 refresh cookie 값을 발급한다")
        void reissue_shouldRotateTokens_whenValid() {
            String originalRefreshToken = "valid_refresh_token";
            UUID userId = UUID.randomUUID();

            RefreshToken storedToken = mock(RefreshToken.class);
            given(storedToken.getUserId()).willReturn(userId);
            given(refreshSessionService.requireActiveForRotation(originalRefreshToken)).willReturn(storedToken);

            User user = User.builder().id(userId).status(UserStatus.ACTIVE).email("user@test.com").build();
            given(refreshSessionService.resolveUserId(originalRefreshToken)).willReturn(Optional.of(userId));
            given(lifecycleFence.lockActive(userId)).willReturn(user);
            given(refreshSessionService.rotate(storedToken, null))
                    .willReturn(new RefreshSessionService.IssuedRefreshToken("new_refresh_token", 604800L, 100L));
            given(tokenProvider.generateAccessToken(nullable(Authentication.class))).willReturn("new_access_token");

            TokenReissueResult response = authService.reissue(originalRefreshToken, null);

            assertThat(response.accessToken()).isEqualTo("new_access_token");
            assertThat(response.accessExpiresIn()).isEqualTo(1800L);
            assertThat(response.refreshToken()).isEqualTo("new_refresh_token");
            assertThat(response.refreshExpiresIn()).isEqualTo(604800L);

            var order = inOrder(refreshSessionService, lifecycleFence);
            order.verify(refreshSessionService).resolveUserId(originalRefreshToken);
            order.verify(lifecycleFence).lockActive(userId);
            order.verify(refreshSessionService).requireActiveForRotation(originalRefreshToken);
            order.verify(refreshSessionService).rotate(storedToken, null);
        }

        @Test
        @DisplayName("입력된 토큰이 null인 경우 refresh session 검증 예외를 그대로 전달한다")
        void reissue_shouldThrow_whenInputInvalid() {
            given(refreshSessionService.resolveUserId(null)).willReturn(Optional.empty());

            assertThatThrownBy(() -> authService.reissue(null, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        @Test
        @DisplayName("DB에 존재하지 않는 토큰으로 재발급 시도 시 거절한다")
        void reissue_shouldThrow_whenTokenNotFoundInDB() {
            String unknownToken = "hijacked_token_value";
            given(refreshSessionService.resolveUserId(unknownToken)).willReturn(Optional.empty());

            assertThatThrownBy(() -> authService.reissue(unknownToken, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.INVALID_REFRESH_TOKEN);
        }

        @Test
        @DisplayName("만료된 토큰은 refresh session service 정책에 따라 거절한다")
        void reissue_shouldThrow_whenTokenExpired() {
            String expiredToken = "expired_token";
            UUID userId = UUID.randomUUID();
            given(refreshSessionService.resolveUserId(expiredToken)).willReturn(Optional.of(userId));
            given(lifecycleFence.lockActive(userId)).willReturn(User.builder()
                    .id(userId).status(UserStatus.ACTIVE).email("user@test.com").build());
            given(refreshSessionService.requireActiveForRotation(expiredToken))
                    .willThrow(new RefreshTokenTerminalException(ErrorCode.TOKEN_EXPIRED));

            assertThatThrownBy(() -> authService.reissue(expiredToken, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.TOKEN_EXPIRED);
        }

        @Test
        @DisplayName("계정이 BANNED 또는 INACTIVE 상태인 경우 토큰의 유효성과 관계없이 세션을 차단한다")
        void reissue_shouldThrow_whenUserInactive() {
            String token = "valid_token";
            UUID userId = UUID.randomUUID();

            given(refreshSessionService.resolveUserId(token)).willReturn(Optional.of(userId));
            given(lifecycleFence.lockActive(userId)).willThrow(new BusinessException(ErrorCode.ACCESS_DENIED));

            assertThatThrownBy(() -> authService.reissue(token, null))
                    .isInstanceOf(BusinessException.class)
                    .extracting("errorCode")
                    .isEqualTo(ErrorCode.ACCESS_DENIED);
        }
    }

    @Nested
    @DisplayName("로그아웃 로직 (Logout)")
    class LogoutTest {

        @Test
        @DisplayName("로그아웃 시 해당 유저의 리프레시 세션을 무효화한다")
        void logout_shouldRevokeRefreshSessions() {
            UUID userId = UUID.randomUUID();

            authService.logout(userId);

            verify(refreshSessionService).revokeAllForUser(userId);
        }
    }
}
