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
import com.java.bukae.user.dto.MallConfigRequest;
import com.java.bukae.user.dto.MallConfigResponse;
import com.java.bukae.user.entity.User;
import com.java.bukae.user.service.UserMallConfigService;
import com.java.bukae.user.service.UserService;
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
 * <h2>UserController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * 사용자 본인 정보 조회, 쇼핑몰 설정 관리 기능을 검증합니다.<br>
 * {@code @WebMvcTest}를 사용하여 웹 계층만 테스트하며, DTO 검증 및 서비스 호출 여부를 확인합니다.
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

        // --- Security Mocks (환경변수 의존성 제거) ---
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
        @DisplayName("내 정보 조회(GET): 인증된 사용자의 이메일과 이름을 반환한다")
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

        @Test
        @DisplayName("내 쇼핑몰 설정 조회(GET): 200 OK와 리스트를 반환한다")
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
        @DisplayName("쇼핑몰 설정 저장(POST): 유효한 요청이면 200 OK와 저장 결과를 반환한다")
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
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(objectMapper.writeValueAsString(request)))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.mallType").value("COUPANG"))
                                .andExpect(jsonPath("$.trackingId").value("my_tracking_id"));
        }

        @Test
        @DisplayName("쇼핑몰 설정 저장(POST): 잘못된 MallType 요청 시 400 Bad Request를 반환한다")
        void saveMallConfig_shouldReturn400_whenInvalidMallType() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                // 정규식(Pattern) 검증에 위배되는 값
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
                                .andExpect(status().isBadRequest()); // ArgumentNotValidException 발생
        }

        @Test
        @DisplayName("쇼핑몰 설정 저장(POST): 트래킹 ID가 비어있으면 400 Bad Request를 반환한다")
        void saveMallConfig_shouldReturn400_whenTrackingIdEmpty() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                MallConfigRequest request = new MallConfigRequest("COUPANG", ""); // Blank ID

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
