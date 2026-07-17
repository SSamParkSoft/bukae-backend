package com.java.bukae.user.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.csrf.RefreshOriginValidator;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.dto.auth.TokenReissueResult;
import com.java.bukae.user.service.auth.AuthService;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * <h2>AuthController web slice test</h2>
 * <p>
 * 인증/인가 API의 핵심인 토큰 재발급 및 로그아웃 기능을 검증합니다.
 * </p>
 */
@WebMvcTest(AuthController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class AuthControllerTest {

        @Autowired
        private MockMvc mockMvc;

        @MockitoBean
        private AuthService authService;

        // --- [Security Infrastructure Mocks] ---
        @MockitoBean
        private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
        @MockitoBean
        private JwtAccessDeniedHandler jwtAccessDeniedHandler;
        @MockitoBean
        private CustomOAuth2UserService customOAuth2UserService;
        @MockitoBean
        private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
        @MockitoBean
        private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        @MockitoBean
        private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
        @MockitoBean
        private JwtDecoder jwtDecoder;
        @MockitoBean
        private RefreshOriginValidator refreshOriginValidator;

        @MockitoBean
        private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
        @MockitoBean
        private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
        @MockitoBean
        private RateLimitConfig rateLimitConfig;
        @MockitoBean
        private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;

        @BeforeEach
        void setUp() {
                // RateLimitFilter Bypass
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Nested
        @DisplayName("Token Reissue API")
        class ReissueTest {

                @Test
                @DisplayName("refreshToken_shouldReturn200_whenValid: 유효한 RefreshToken 요청 시 200 OK와 신규 access token만 본문에 반환한다")
                void refreshToken_shouldReturn200_whenValid() throws Exception {
                        // given
                        String oldRefreshToken = "old-refresh-token";

                        TokenReissueResult mockResponse = TokenReissueResult.of(
                                        "new-access-token",
                                        1800L,
                                        "new-refresh-token",
                                        604800L);
                        given(authService.reissue(anyString(), org.mockito.ArgumentMatchers.any())).willReturn(mockResponse);

                        // when & then
                        mockMvc.perform(post("/api/v1/auth/refresh")
                                        .secure(true)
                                        .with(csrf()) // POST Essential
                                        .cookie(new Cookie("refresh_token", oldRefreshToken)))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$.accessToken").value("new-access-token"))
                                        .andExpect(jsonPath("$.refreshToken").doesNotExist())
                                        .andExpect(jsonPath("$.refreshExpiresIn").doesNotExist())
                                        .andExpect(cookie().value("refresh_token", "new-refresh-token"))
                                        .andExpect(header().stringValues("Set-Cookie",
                                                        org.hamcrest.Matchers.hasItem(org.hamcrest.Matchers.allOf(
                                                                        org.hamcrest.Matchers.containsString("refresh_token=new-refresh-token"),
                                                                        org.hamcrest.Matchers.containsString("Path=/"),
                                                                        org.hamcrest.Matchers.containsString("Max-Age=604800"),
                                                                        org.hamcrest.Matchers.containsString("Secure"),
                                                                        org.hamcrest.Matchers.containsString("HttpOnly"),
                                                                        org.hamcrest.Matchers.containsString("SameSite=Lax")))));
                }
        }

        @Nested
        @DisplayName("Logout API")
        class LogoutTest {

                @Test
                @DisplayName("logout_shouldReturn204_andClearCookie: 로그아웃 성공 시 204 반환 및 쿠키 삭제 헤더를 설정한다")
                void logout_shouldReturn204_andClearCookie() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                        Collections.emptyList());

                        // when & then
                        mockMvc.perform(post("/api/v1/auth/logout")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .cookie(new Cookie("refresh_token", "some-token")))
                                        .andDo(print())
                                        .andExpect(status().isNoContent()) // 204 No Content
                                        .andExpect(cookie().maxAge("refresh_token", 0)) // Max-Age=0 (Deletion)
                                        .andExpect(cookie().value("refresh_token", ""));

                        verify(authService).logout(userId);
                }
        }
}
