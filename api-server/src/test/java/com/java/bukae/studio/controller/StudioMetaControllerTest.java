package com.java.bukae.studio.controller;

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
import com.java.bukae.studio.dto.StudioMetaRequest;
import com.java.bukae.studio.service.StudioMetaService;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

import java.util.Collections;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>StudioMetaController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * 영상의 제목, 상세설명, 해시태그를 생성하는 메타데이터 API를 검증합니다.<br>
 * 세 가지 엔드포인트(/titles, /descriptions, /hashtags)가 공통 DTO를 사용하므로,
 * 공통적인 검증 로직이 잘 동작하는지 확인합니다.
 * </p>
 */
@WebMvcTest(StudioMetaController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class StudioMetaControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private StudioMetaService studioMetaService;

        // --- Security Mocks ---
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
        @MockitoBean
        private com.java.bukae.config.RateLimitConfig rateLimitConfig;

        @BeforeEach
        void setUp() {
                // RateLimitFilter가 정상 동작하도록 Bucket Mocking
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Test
        @DisplayName("제목 생성(POST): 정상 요청 시 200 OK")
        void createTitle_shouldReturn200() throws Exception {
                performRequest("/api/v1/studio/meta/titles");
        }

        @Test
        @DisplayName("설명 생성(POST): 정상 요청 시 200 OK")
        void createDescription_shouldReturn200() throws Exception {
                performRequest("/api/v1/studio/meta/descriptions");
        }

        @Test
        @DisplayName("해시태그 생성(POST): 정상 요청 시 200 OK")
        void createHashtags_shouldReturn200() throws Exception {
                performRequest("/api/v1/studio/meta/hashtags");
        }

        @Test
        @DisplayName("제목 생성(POST): 필수 값 누락 시 400 Bad Request")
        void createTitle_shouldReturn400_whenInvalid() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());
                StudioMetaRequest request = new StudioMetaRequest("", ""); // Empty

                // when & then
                mockMvc.perform(post("/api/v1/studio/meta/titles")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf()))
                                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                .andDo(print())
                                .andExpect(status().isBadRequest());
        }

        // Helper Method
        private void performRequest(String url) throws Exception {
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());
                StudioMetaRequest request = new StudioMetaRequest("Desc", "Script");

                mockMvc.perform(post(Objects.requireNonNull(url))
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf()))
                                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                .andDo(print())
                                .andExpect(status().isOk());
        }
}
