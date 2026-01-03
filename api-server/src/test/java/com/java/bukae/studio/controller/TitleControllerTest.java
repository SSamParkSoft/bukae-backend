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
import com.java.bukae.studio.dto.CreateTitleRequest;
import com.java.bukae.studio.service.TitleService;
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
 * <h2>TitleController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * AI 기반 제목 생성 API를 검증합니다.<br>
 * 간단한 POST 요청이지만, 데이터 유효성 검증(@Valid)이 핵심 포인트입니다.
 * </p>
 */
@WebMvcTest(TitleController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class TitleControllerTest {

        @Autowired
        private MockMvc mockMvc;
        @Autowired
        private ObjectMapper objectMapper;

        @MockitoBean
        private TitleService titleService;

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
        @DisplayName("제목 생성(POST): 유효한 데이터면 200 OK와 제목 후보를 반환한다")
        void createTitle_shouldReturn200() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());

                CreateTitleRequest request = new CreateTitleRequest("Good Product", "Scene 1: Hello");

                // when & then
                mockMvc.perform(post("/api/v1/studio/titles")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf()))
                                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                .andDo(print())
                                .andExpect(status().isOk());
        }

        @Test
        @DisplayName("제목 생성(POST): 설명이나 대본이 비어있으면 400 Bad Request를 반환한다")
        void createTitle_shouldReturn400_whenEmpty() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());

                // @NotBlank Violation
                CreateTitleRequest request = new CreateTitleRequest("", "");

                // when & then
                mockMvc.perform(post("/api/v1/studio/titles")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf()))
                                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                .andDo(print())
                                .andExpect(status().isBadRequest());
        }

        @Test
        @DisplayName("제목 생성(POST): 설명이 500자를 초과하면 400 Bad Request를 반환한다 (경계값 테스트)")
        void createTitle_shouldReturn400_whenTooLong() throws Exception {
                // given
                UserPrincipal principal = UserPrincipal.createFromToken(UUID.randomUUID(), "user@test.com",
                                Collections.emptyList());

                String longDescription = "A".repeat(501);
                CreateTitleRequest request = new CreateTitleRequest(longDescription, "Valid Script");

                // when & then
                mockMvc.perform(post("/api/v1/studio/titles")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf()))
                                .contentType(Objects.requireNonNull(MediaType.APPLICATION_JSON))
                                .content(Objects.requireNonNull(objectMapper.writeValueAsString(request))))
                                .andDo(print())
                                .andExpect(status().isBadRequest());
        }
}
