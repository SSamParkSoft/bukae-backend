package com.java.bukae.project.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.service.ProjectGenerationService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import java.util.Collections;
import java.util.Objects;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;

import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ProjectGenerationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ProjectWorkflowControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private ProjectGenerationService projectGenerationService;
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
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean
    private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

    @BeforeEach
    void setUp() throws Exception {
        Bucket bucket = Mockito.mock(Bucket.class);
        given(bucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(bucket);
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
    void benchmarkSubmitRoute_isRemoved() throws Exception {
        mockMvc.perform(post("/api/v1/projects/{projectId}/benchmark", UUID.randomUUID())
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal(), null, principal().getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"sourceUrl\":\"https://youtu.be/removed\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    void benchmarkAnalysisRoute_isRemoved() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{projectId}/benchmark-analysis", UUID.randomUUID())
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal(), null, principal().getAuthorities())))))
                .andExpect(status().isNotFound());
    }

    @Test
    void benchmarkSceneTranscriptRoute_isRemoved() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{projectId}/benchmark-analysis/scene-transcripts", UUID.randomUUID())
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal(), null, principal().getAuthorities())))))
                .andExpect(status().isNotFound());
    }

    private UserPrincipal principal() {
        return UserPrincipal.createFromToken(UUID.randomUUID(), "route-test@example.com", Collections.emptyList());
    }
}
