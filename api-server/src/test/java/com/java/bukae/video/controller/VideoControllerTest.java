package com.java.bukae.video.controller;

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
import com.java.bukae.video.dto.VideoResponse;
import com.java.bukae.video.service.VideoService;
import io.github.bucket4j.Bucket;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>VideoController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * 비디오 조회, 목록 조회, 삭제, 시퀀스 생성 등 핵심 비디오 기능을 검증합니다.<br>
 * {@code @WebMvcTest}를 사용하여 웹 계층만 독립적으로 테스트하며,
 * 인증된 사용자(UserPrincipal)가 주입되었을 때 컨트롤러가 올바르게 동작하는지 확인합니다.
 * </p>
 */
@WebMvcTest(VideoController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class VideoControllerTest {

        @Autowired
        private MockMvc mockMvc;

        @MockitoBean
        private VideoService videoService;

        // --- Security Mocks (환경변수 의존성 제거용) ---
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
        private com.java.bukae.config.RateLimitConfig rateLimitConfig;

        @BeforeEach
        void setUp() {
                // RateLimitFilter가 정상 동작하도록 Bucket Mocking
                Bucket mockBucket = Mockito.mock(Bucket.class);
                given(mockBucket.tryConsume(1)).willReturn(true);
                given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        }

        @Test
        @DisplayName("비디오 상세 조회: 본인의 비디오라면 200 OK와 상세 정보를 반환한다")
        void getVideo_shouldReturn200_whenOwner() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UUID videoId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                VideoResponse mockResponse = new VideoResponse(
                                videoId,
                                userId,
                                "Test Video",
                                "Description",
                                "http://file.url",
                                "https://partner.link",
                                null,
                                Collections.emptyList(),
                                1L,
                                null);

                given(videoService.getVideo(userId, videoId)).willReturn(mockResponse);

                // when & then
                mockMvc.perform(get("/api/v1/videos/{videoId}", videoId)
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.id").value(videoId.toString()))
                                .andExpect(jsonPath("$.title").value("Test Video"));
        }

        @Test
        @DisplayName("비디오 상세 조회: 존재하지 않는 비디오 조회 시 에러를 반환한다 (500 Internal Server Error)")
        void getVideo_shouldThrowException_whenNotFound() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UUID videoId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                given(videoService.getVideo(userId, videoId))
                                .willThrow(new IllegalArgumentException("Video Not Found"));

                // when & then
                mockMvc.perform(get("/api/v1/videos/{videoId}", videoId)
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))))
                                .andDo(print())
                                .andExpect(status().isInternalServerError()); // Default unhandled exception
        }

        @Test
        @DisplayName("내 비디오 목록 조회: 200 OK와 리스트를 반환한다")
        void getMyVideos_shouldReturn200() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                given(videoService.getMyVideos(userId)).willReturn(List.of());

                // when & then
                mockMvc.perform(get("/api/v1/videos")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities())))))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$").isArray());
        }

        @Test
        @DisplayName("비디오 삭제: 정상 요청 시 204 No Content를 반환한다")
        void deleteVideo_shouldReturn204() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UUID videoId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                // when & then
                mockMvc.perform(delete("/api/v1/videos/{videoId}", videoId)
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf())))
                                .andDo(print())
                                .andExpect(status().isNoContent());

                verify(videoService).deleteVideo(userId, videoId);
        }

        @Test
        @DisplayName("시퀀스 발급: 요청 시 200 OK와 다음 시퀀스 번호를 반환한다")
        void getNextSequence_shouldReturn200() throws Exception {
                // given
                UUID userId = UUID.randomUUID();
                UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com",
                                Collections.emptyList());

                given(videoService.reserveNextSequence(userId)).willReturn(100L);

                // when & then
                mockMvc.perform(post("/api/v1/videos/sequence")
                                .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(principal, null,
                                                                principal.getAuthorities()))))
                                .with(Objects.requireNonNull(csrf())))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$.sequence").value(100));
        }
}
