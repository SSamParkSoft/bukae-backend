package com.java.bukae.user.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.dto.account.WithdrawalCheckResponse;
import com.java.bukae.user.service.account.UserService;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>UserController web slice test</h2>
 * <p>
 * 사용자 본인 정보 조회 API의 security wiring과 응답 포맷을 검증합니다.
 * </p>
 */
@WebMvcTest(UserController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class UserControllerTest {

        @Autowired
        private MockMvc mockMvc;

        @MockitoBean
        private UserService userService;
        @MockitoBean
        private com.java.bukae.user.service.account.AccountWithdrawalService accountWithdrawalService;
        @MockitoBean
        private com.java.bukae.user.service.account.AccountWithdrawalFeatureGate accountWithdrawalFeatureGate;

        // --- Security & Filter Dependency Mocks ---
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
        @DisplayName("Get My Info API")
        class GetMyInfoTest {

                @Test
                @DisplayName("getCurrentUser_shouldReturn200: 인증된 사용자의 정보를 조회하면 200 OK와 UserResponse를 반환한다")
                void getCurrentUser_shouldReturn200() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                        Collections.emptyList());

                        User mockUser = User.builder()
                                        .id(userId)
                                        .email("user@test.com")
                                        .name("Tester")
                                        .build();

                        given(userService.getById(userId)).willReturn(mockUser);

                        // when & then
                        mockMvc.perform(get("/api/v1/users/me")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities()))))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$.email").value("user@test.com"))
                                        .andExpect(jsonPath("$.name").value("Tester"));
                }
        }

        @Test
        void withdrawalCheck_whenFeatureDisabled_returns404WithoutServiceCall() throws Exception {
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

                mockMvc.perform(get("/api/v1/users/me/withdrawal-check")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isNotFound());

                verifyNoInteractions(accountWithdrawalService);
        }

        @Test
        void withdrawalCheck_whenAllowed_returnsCheckResponse() throws Exception {
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
                given(accountWithdrawalFeatureGate.allows(userId)).willReturn(true);
                given(accountWithdrawalService.check(userId)).willReturn(WithdrawalCheckResponse.allowedResponse());

                mockMvc.perform(get("/api/v1/users/me/withdrawal-check")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.allowed").value(true))
                        .andExpect(jsonPath("$.code").value("ACCOUNT_WITHDRAWAL_ALLOWED"));
        }

        @Test
        void withdraw_whenFeatureDenied_returns404WithoutServiceCall() throws Exception {
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

                mockMvc.perform(delete("/api/v1/users/me")
                                .with(csrf())
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isNotFound());

                verifyNoInteractions(accountWithdrawalService);
        }

        @Test
        void withdraw_whenBlocked_returns409WithLatestBlockers() throws Exception {
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
                given(accountWithdrawalFeatureGate.allows(userId)).willReturn(true);
                given(accountWithdrawalService.withdraw(userId)).willReturn(WithdrawalCheckResponse.blocked(
                        java.util.List.of(new com.java.bukae.user.dto.account.WithdrawalBlockerResponse(
                                "ACTIVE_SUBSCRIPTION", "이용 중인 구독을 먼저 정리해 주세요."))));

                mockMvc.perform(delete("/api/v1/users/me")
                                .with(csrf())
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isConflict())
                        .andExpect(jsonPath("$.code").value("ACCOUNT_WITHDRAWAL_BLOCKED"))
                        .andExpect(jsonPath("$.blockers[0].code").value("ACTIVE_SUBSCRIPTION"));
                verify(accountWithdrawalService).withdraw(userId);
        }

        @Test
        void withdraw_afterCookieAccountChanged_rejectsBeforeMutation() throws Exception {
                var principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com", Collections.emptyList());
                mockMvc.perform(delete("/api/v1/users/me")
                                .header("X-Expected-User-Id", UUID.randomUUID().toString())
                                .with(csrf())
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isForbidden());
                verifyNoInteractions(accountWithdrawalService, accountWithdrawalFeatureGate);
        }

        @Test
        void withdraw_whenAllowed_returns204() throws Exception {
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
                given(accountWithdrawalFeatureGate.allows(userId)).willReturn(true);
                given(accountWithdrawalService.withdraw(userId)).willReturn(WithdrawalCheckResponse.allowedResponse());

                mockMvc.perform(delete("/api/v1/users/me")
                                .header("X-Expected-User-Id", userId.toString())
                                .with(csrf())
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                        new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()))))
                        .andExpect(status().isNoContent());
        }
}
