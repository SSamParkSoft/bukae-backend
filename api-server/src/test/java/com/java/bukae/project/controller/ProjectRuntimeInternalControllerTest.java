package com.java.bukae.project.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.runtime.ProjectRuntimeInternalService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProjectRuntimeInternalController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.internal.worker-progress-token=test-progress-token"
})
class ProjectRuntimeInternalControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @MockitoBean
    private ProjectRuntimeInternalService projectRuntimeInternalService;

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
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

    @BeforeEach
    void setUp() throws Exception {
        Bucket mockBucket = Mockito.mock(Bucket.class);
        given(mockBucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);

        willAnswer(invocation -> {
            HttpServletResponse response = invocation.getArgument(1);
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return null;
        }).given(jwtAuthenticationEntryPoint).commence(any(), any(), any());

        willAnswer(invocation -> {
            HttpServletResponse response = invocation.getArgument(1);
            response.sendError(HttpServletResponse.SC_FORBIDDEN);
            return null;
        }).given(jwtAccessDeniedHandler).handle(any(), any(), any());
    }

    @Test
    @DisplayName("internal benchmark progress API는 토큰이 맞으면 progress를 저장해야 한다")
    void updateBenchmarkProgress_shouldAcceptInternalToken() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();
        Map<String, Object> progress = Map.of(
                "stage", "scene_summary",
                "percent", 62
        );

        mockMvc.perform(post(
                        "/api/internal/project-runtime/projects/{projectId}/benchmark-submissions/{submissionId}/progress",
                        projectId,
                        submissionId
                )
                        .header("X-Bukae-Internal-Token", "test-progress-token")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(progress)))
                .andExpect(status().isNoContent());

        verify(projectRuntimeInternalService).updateBenchmarkProgress(eq(projectId), eq(submissionId), eq(progress));
    }

    @Test
    @DisplayName("internal benchmark progress API는 잘못된 토큰을 거부해야 한다")
    void updateBenchmarkProgress_shouldRejectInvalidInternalToken() throws Exception {
        UUID projectId = UUID.randomUUID();
        UUID submissionId = UUID.randomUUID();

        mockMvc.perform(post(
                        "/api/internal/project-runtime/projects/{projectId}/benchmark-submissions/{submissionId}/progress",
                        projectId,
                        submissionId
                )
                        .header("X-Bukae-Internal-Token", "wrong-token")
                        .contentType("application/json")
                        .content(objectMapper.writeValueAsString(Map.of("stage", "scene_summary"))))
                .andExpect(status().isUnauthorized());

        verify(projectRuntimeInternalService, never()).updateBenchmarkProgress(any(), any(), any());
    }
}
