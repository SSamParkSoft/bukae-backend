package com.java.bukae.project.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.entity.CommonReferenceAnalysisStatus;
import com.java.bukae.project.ideation.ReferenceIdeationResponse;
import com.java.bukae.project.ideation.ReferenceIdeationService;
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
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReferenceIdeationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ReferenceIdeationControllerTest {
    @Autowired private MockMvc mockMvc;

    @MockitoBean private ReferenceIdeationService service;
    @MockitoBean private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean private JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean private CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
    @MockitoBean private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean private RateLimitConfig rateLimitConfig;
    @MockitoBean private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

    private final UUID userId = UUID.randomUUID();
    private final UserPrincipal principal = UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());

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
        UUID id = UUID.randomUUID();
        given(service.admit(eq(userId), any(), eq("controller-key"))).willReturn(
                new ReferenceIdeationResponse(ReferenceIdeationResponse.SCHEMA_VERSION, id,
                        List.of(UUID.randomUUID(), UUID.randomUUID()), List.of(),
                        CommonReferenceAnalysisStatus.QUEUED, null, null, null, null));
    }

    @Test
    void create_acceptsOnlyTheFrozenClosedRequestShape() throws Exception {
        String body = "{\"sources\":[" + source(UUID.randomUUID(), UUID.randomUUID()) + "," +
                source(UUID.randomUUID(), UUID.randomUUID()) + "]}";
        mockMvc.perform(post("/api/v1/reference-ideations").with(auth()).with(csrf())
                        .header("Idempotency-Key", "controller-key").contentType("application/json").content(body))
                .andExpect(status().isAccepted());
    }

    @Test
    void create_rejectsUnknownRootFields() throws Exception {
        String body = "{\"sources\":[" + source(UUID.randomUUID(), UUID.randomUUID()) + "," +
                source(UUID.randomUUID(), UUID.randomUUID()) + "],\"title\":\"legacy\"}";
        mockMvc.perform(post("/api/v1/reference-ideations").with(auth()).with(csrf())
                        .header("Idempotency-Key", "controller-key").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_rejectsUnknownNestedSourceFields() throws Exception {
        String body = "{\"sources\":[{" +
                "\"sourceId\":\"" + UUID.randomUUID() + "\",\"referenceAnalysisId\":\"" + UUID.randomUUID() +
                "\",\"title\":\"legacy\"}," + source(UUID.randomUUID(), UUID.randomUUID()) + "]}";
        mockMvc.perform(post("/api/v1/reference-ideations").with(auth()).with(csrf())
                        .header("Idempotency-Key", "controller-key").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
    }

    @Test
    void create_rejectsShortUuidStrings() throws Exception {
        String body = "{\"sources\":[{\"sourceId\":\"1-1-1-1-1\",\"referenceAnalysisId\":\"" + UUID.randomUUID() +
                "\"}," + source(UUID.randomUUID(), UUID.randomUUID()) + "]}";
        mockMvc.perform(post("/api/v1/reference-ideations").with(auth()).with(csrf())
                        .header("Idempotency-Key", "controller-key").contentType("application/json").content(body))
                .andExpect(status().isBadRequest());
    }

    private org.springframework.test.web.servlet.request.RequestPostProcessor auth() {
        return authentication(new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    private String source(UUID sourceId, UUID referenceAnalysisId) {
        return "{\"sourceId\":\"" + sourceId + "\",\"referenceAnalysisId\":\"" + referenceAnalysisId + "\"}";
    }
}
