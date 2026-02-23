package com.java.bukae.user.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.dto.mall.MallConfigRequest;
import com.java.bukae.user.dto.mall.MallConfigResponse;
import com.java.bukae.user.entity.account.User;
import com.java.bukae.user.service.mall.UserMallConfigService;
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
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>UserController 통합 테스트 (WebMvcTest)</h2>
 * <p>
 * 사용자 본인 정보 조회 및 쇼핑몰 설정 관리 API를 검증합니다.<br>
 * SecurityConfig 로드를 위해 필요한 의존성을 Mocking 하고, 입력값 유효성 검사 및 응답 포맷을 확인합니다.
 * </p>
 */
@WebMvcTest(UserController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class UserControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private UserService userService;
        @MockitoBean
        private UserMallConfigService userMallConfigService;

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
        private JwtTokenProvider jwtTokenProvider;

        @MockitoBean
        private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
        @MockitoBean
        private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
        @MockitoBean
        private RateLimitConfig rateLimitConfig;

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

        @Nested
        @DisplayName("Mall Config API")
        class MallConfigTest {

                @Test
                @DisplayName("getMyMallConfigs_shouldReturn200: 설정 목록 조회 시 200 OK와 리스트를 반환한다")
                void getMyMallConfigs_shouldReturn200() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                        Collections.emptyList());

                        given(userMallConfigService.getConfigsByUserId(userId)).willReturn(List.of());

                        // when & then
                        mockMvc.perform(get("/api/v1/users/me/mall-configs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities()))))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$").isArray());
                }

                @Test
                @DisplayName("saveMallConfig_shouldReturn200_whenValid: 유효한 요청으로 설정 저장 시 200 OK와 결과를 반환한다")
                void saveMallConfig_shouldReturn200_whenValid() throws Exception {
                        // given
                        UUID userId = UUID.randomUUID();
                        UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                        Collections.emptyList());

                        MallConfigRequest request = new MallConfigRequest("COUPANG", "my_tracking_id");

                        MallConfigResponse response = MallConfigResponse.builder()
                                        .mallType("COUPANG")
                                        .trackingId("my_tracking_id")
                                        .updatedAt(LocalDateTime.now())
                                        .build();

                        given(userMallConfigService.saveOrUpdateConfig(eq(userId), any(MallConfigRequest.class)))
                                        .willReturn(response);

                        // when & then
                        mockMvc.perform(post("/api/v1/users/me/mall-configs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf()) // POST Essential
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isOk())
                                        .andExpect(jsonPath("$.mallType").value("COUPANG"))
                                        .andExpect(jsonPath("$.trackingId").value("my_tracking_id"));
                }

                @Test
                @DisplayName("saveMallConfig_shouldReturn400_whenInvalidMallType: 잘못된 MallType 요청 시 400 Bad Request를 반환한다")
                void saveMallConfig_shouldReturn400_whenInvalidMallType() throws Exception {
                        // given
                        UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                        Collections.emptyList());

                        // Invalid enum/string
                        MallConfigRequest request = new MallConfigRequest("INVALID_MALL", "id");

                        // when & then
                        mockMvc.perform(post("/api/v1/users/me/mall-configs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest());
                }

                @Test
                @DisplayName("saveMallConfig_shouldReturn400_whenTrackingIdEmpty: 트래킹 ID 누락 시 400 Bad Request를 반환한다")
                void saveMallConfig_shouldReturn400_whenTrackingIdEmpty() throws Exception {
                        // given
                        UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                        Collections.emptyList());

                        MallConfigRequest request = new MallConfigRequest("COUPANG", "");

                        // when & then
                        mockMvc.perform(post("/api/v1/users/me/mall-configs")
                                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                        new UsernamePasswordAuthenticationToken(principal, null,
                                                                        principal.getAuthorities())))
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(objectMapper.writeValueAsString(request)))
                                        .andDo(print())
                                        .andExpect(status().isBadRequest());
                }
        }
}
