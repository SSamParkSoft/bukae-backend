package com.java.bukae.project.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.project.dto.response.ReferenceCategoryResponse;
import com.java.bukae.project.service.ReferenceIntelligenceService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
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

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(ReferenceCategoryController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class ReferenceCategoryControllerTest {

    @Autowired private MockMvc mockMvc;
    @MockitoBean private ReferenceIntelligenceService referenceIntelligenceService;
    @MockitoBean private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean private JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean private CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean private HttpCookieOAuth2AuthorizationRequestRepository httpCookieOAuth2AuthorizationRequestRepository;
    @MockitoBean private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean private RateLimitConfig rateLimitConfig;
    @MockitoBean private UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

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
    void update_returnsExistingCategoryResponseContract() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UserPrincipal principal = principal(userId);
        given(referenceIntelligenceService.updateCategory(eq(userId), eq(categoryId), any()))
                .willReturn(new ReferenceCategoryResponse(categoryId, "Renamed", LocalDateTime.now()));

        mockMvc.perform(patch("/api/v1/reference-categories/{categoryId}", categoryId)
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"name\":\"Renamed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryId").value(categoryId.toString()))
                .andExpect(jsonPath("$.name").value("Renamed"));
    }

    @Test
    void update_rejectsNameLongerThanCreateLimit() throws Exception {
        UUID userId = UUID.randomUUID();
        UserPrincipal principal = principal(userId);

        mockMvc.perform(patch("/api/v1/reference-categories/{categoryId}", UUID.randomUUID())
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"name\":\"" + "a".repeat(41) + "\"}"))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(referenceIntelligenceService);
    }

    @Test
    void delete_returnsNoContent() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID categoryId = UUID.randomUUID();
        UserPrincipal principal = principal(userId);

        mockMvc.perform(delete("/api/v1/reference-categories/{categoryId}", categoryId)
                        .with(Objects.requireNonNull(authentication(new UsernamePasswordAuthenticationToken(
                                principal, null, principal.getAuthorities()))))
                        .with(csrf()))
                .andExpect(status().isNoContent());

        verify(referenceIntelligenceService).deleteCategory(userId, categoryId);
    }

    private UserPrincipal principal(UUID userId) {
        return UserPrincipal.createFromToken(userId, "user@test.com", Collections.emptyList());
    }
}
