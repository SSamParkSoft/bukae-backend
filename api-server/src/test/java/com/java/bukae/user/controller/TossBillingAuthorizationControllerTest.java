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
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.service.billing.TossBillingAuthorizationConfirmService;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TossBillingAuthorizationController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.billing.purchase-enabled=true",
        "app.billing.payment-adapter=toss",
        "app.toss.client-key=test-client-key",
        "app.toss.api-base-url=https://api.tosspayments.com",
        "app.toss.return-base-url=https://sandbox.bukae.app/billing/toss",
        "app.toss.secret-key=test-secret-key",
        "app.toss.encryption-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=",
        "app.toss.encryption-key-version=1"
})
class TossBillingAuthorizationControllerTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UserPrincipal PRINCIPAL = UserPrincipal.createFromToken(
            USER_ID, "billing@test.com", Collections.emptyList());

    @Autowired MockMvc mockMvc;

    @MockitoBean TossBillingAuthorizationConfirmService service;
    @MockitoBean JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    @MockitoBean com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
    @MockitoBean org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean RateLimitConfig rateLimitConfig;
    @MockitoBean com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;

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
    }

    @Test
    void unauthenticatedConfirmIsRejectedWithoutCallingService() throws Exception {
        mockMvc.perform(post("/api/v1/user/billing/toss/billing-authorizations/confirm")
                        .contentType("application/json")
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID + "\",\"authKey\":\"auth\",\"customerKey\":\"customer\"}"))
                .andExpect(status().isUnauthorized());
        Mockito.verifyNoInteractions(service);
    }

    @Test
    void returnsOnlyConfirmResponseContract() throws Exception {
        given(service.confirm(eq(USER_ID), any())).willReturn(new TossBillingAuthorizationConfirmResponse(
                SESSION_ID, "DONE", UUID.randomUUID(), UUID.randomUUID(), 7_000L));

        mockMvc.perform(post("/api/v1/user/billing/toss/billing-authorizations/confirm")
                        .with(authenticated())
                        .contentType("application/json")
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID + "\",\"authKey\":\"auth\",\"customerKey\":\"customer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkoutSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.status").value("DONE"))
                .andExpect(jsonPath("$.grantedCredits").value(7_000));
    }

    private RequestPostProcessor authenticated() {
        return authentication(new UsernamePasswordAuthenticationToken(
                PRINCIPAL, null, PRINCIPAL.getAuthorities()));
    }
}
