package com.java.bukae.user.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.service.billing.TossWebhookIngestionService;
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

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TossBillingWebhookController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class TossBillingWebhookControllerTest {
    @Autowired MockMvc mockMvc;
    @MockitoBean TossWebhookIngestionService ingestionService;
    @MockitoBean JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    @MockitoBean com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
    @MockitoBean org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean RateLimitConfig rateLimitConfig;
    @MockitoBean UserAccessTokenValidator userAccessTokenValidator;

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
    void acceptsUnauthenticatedWebhookAndDelegatesDurableIngest() throws Exception {
        mockMvc.perform(post("/api/v1/billing/webhooks/toss")
                        .header("tosspayments-webhook-transmission-id", "transmission-1")
                        .header("tosspayments-webhook-transmission-time", "2026-07-23T00:00:00Z")
                        .header("tosspayments-webhook-transmission-retried-count", "0")
                        .contentType("application/json")
                        .content("{\"eventType\":\"PAYMENT_STATUS_CHANGED\",\"data\":{\"orderId\":\"order-1\"}}"))
                .andExpect(status().isOk());

        verify(ingestionService).ingest(any(), org.mockito.ArgumentMatchers.eq("transmission-1"),
                org.mockito.ArgumentMatchers.eq("2026-07-23T00:00:00Z"), org.mockito.ArgumentMatchers.eq("0"));
    }

    @Test
    void malformedJsonIsRejectedBeforeIngest() throws Exception {
        mockMvc.perform(post("/api/v1/billing/webhooks/toss")
                        .contentType("application/json")
                        .content("not-json"))
                .andExpect(status().isBadRequest());
        Mockito.verifyNoInteractions(ingestionService);
    }
}
