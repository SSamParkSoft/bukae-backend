package com.java.bukae.user.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2SuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.dto.RefreshTokenRequest;
import com.java.bukae.user.dto.TokenResponse;
import com.java.bukae.user.service.AuthService;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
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
 * <h2>AuthController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * 인증/인가 로직의 핵심인 Refresh Token 재발급과 로그아웃 기능을 검증합니다.
 * 외부 의존성(DB, Redis 등) 없이 컨트롤러 레이어만 격리하여 테스트합니다.
 * </p>
 * <p>
 * <b>테스트 전략:</b>
 * <ul>
 * <li><b>Security Mocking:</b> 실제 SecurityConfig를 로드하되, 내부 의존빈은 Mock으로 대체하여 환경
 * 변수 의존성을 제거합니다.</li>
 * <li><b>Cookie Assertion:</b> 로그아웃 시 클라이언트 측 쿠키가 실제로 만료(Max-Age=0) 처리되는지 헤더를
 * 검증합니다.</li>
 * </ul>
 * </p>
 */
@WebMvcTest(AuthController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class AuthControllerTest {

        @Autowired
        private MockMvc mockMvc;

        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private AuthService authService;

        // --- [Security Infrastructure Mocks] ---
        // SecurityConfig 구동을 위한 필수 빈 Mocking (실제 로직은 수행하지 않음)
        @MockitoBean
        private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
        @MockitoBean
        private JwtAccessDeniedHandler jwtAccessDeniedHandler;
        @MockitoBean
        private CustomOAuth2UserService customOAuth2UserService;
        @MockitoBean
        private OAuth2SuccessHandler oAuth2SuccessHandler;
        @MockitoBean
        private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
        @MockitoBean
        private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
        @MockitoBean
        private JwtTokenProvider jwtTokenProvider;

        @Test
        @DisplayName("토큰 재발급 요청 시 유효한 RefreshToken을 보내면 200 OK와 새로운 토큰 쌍을 반환한다")
        void refreshToken_shouldReturnNewToken_whenValidParam() throws Exception {
                // given
                String oldRefreshToken = "old-refresh-token";
                RefreshTokenRequest request = new RefreshTokenRequest(oldRefreshToken);

                TokenResponse mockResponse = TokenResponse.of("new-access-token", 1800L, "new-refresh-token", 604800L);
                given(authService.reissue(anyString())).willReturn(mockResponse);

                // when & then
                mockMvc.perform(post("/api/v1/auth/refresh")
                                .with(csrf()) // POST 요청 시 CSRF 토큰 필수
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.accessToken").value("new-access-token"))
                                .andExpect(jsonPath("$.refreshToken").value("new-refresh-token"));
        }

        @Test
        @DisplayName("로그아웃 요청 시 AuthService 호출과 함께 Refresh Token 쿠키 삭제 헤더가 설정되어야 한다")
        void logout_shouldClearCookieAndCallService() throws Exception {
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
                                .cookie(new Cookie("refresh_token", "some-token"))) // 기존 쿠키 시뮬레이션
                                .andDo(print())
                                .andExpect(status().isNoContent()) // 204 No Content
                                .andExpect(cookie().maxAge("refresh_token", 0)) // ✅ 핵심: 쿠키 만료 검증
                                .andExpect(cookie().value("refresh_token", "")); // 값 삭제 확인

                // Verify: 서비스 로그아웃 로직(Redis 삭제 등)이 호출되었는지 확인
                verify(authService).logout(userId);
        }
}
