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
import com.java.bukae.user.dto.billing.SubscriptionManagementResponse;
import com.java.bukae.user.service.billing.SubscriptionManagementService;
import com.java.bukae.user.service.subscription.SubscriptionRefundQuoteService;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.http.MediaType.APPLICATION_JSON;

@WebMvcTest(SubscriptionManagementController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.billing.purchase-enabled=false",
        "app.billing.payment-adapter=disabled"
})
class SubscriptionManagementControllerTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final UserPrincipal PRINCIPAL = UserPrincipal.createFromToken(
            USER_ID, "billing@test.com", Collections.singleton(new SimpleGrantedAuthority("ROLE_USER")));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private SubscriptionManagementService managementService;
    @MockitoBean private SubscriptionRefundQuoteService refundQuoteService;
    @MockitoBean private JwtAuthenticationEntryPoint jwtAuthenticationEntryPoint;
    @MockitoBean private JwtAccessDeniedHandler jwtAccessDeniedHandler;
    @MockitoBean private CustomOAuth2UserService customOAuth2UserService;
    @MockitoBean private OAuth2AuthenticationSuccessHandler oAuth2SuccessHandler;
    @MockitoBean private OAuth2AuthenticationFailureHandler oAuth2FailureHandler;
    @MockitoBean private HttpCookieOAuth2AuthorizationRequestRepository authorizationRequestRepository;
    @MockitoBean private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
    @MockitoBean private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean private RateLimitConfig rateLimitConfig;
    @MockitoBean private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;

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
    void unauthenticatedCurrentDoesNotCallService() throws Exception {
        mockMvc.perform(get("/api/v1/user/billing/subscription"))
                .andExpect(status().isUnauthorized());
        Mockito.verifyNoInteractions(managementService);
    }

    @Test
    void currentWithoutSubscriptionReturnsNoContent() throws Exception {
        given(managementService.current(USER_ID)).willReturn(null);

        mockMvc.perform(get("/api/v1/user/billing/subscription")
                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(PRINCIPAL, null, PRINCIPAL.getAuthorities()))))
                .andExpect(status().isNoContent());
    }

    @Test
    void currentFallbackIncludesProductCodeForEndedSubscription() throws Exception {
        given(managementService.current(USER_ID)).willReturn(new SubscriptionManagementResponse(
                SUBSCRIPTION_ID, ProductCode.PRO_SIX_MONTH, SubscriptionStatus.ENDED,
                null, null, false, null, null, null,
                new SubscriptionManagementResponse.RefundSummary(0L, com.java.bukae.user.dto.billing.BillingRefundStatus.NONE, null),
                true));

        mockMvc.perform(get("/api/v1/user/billing/subscription")
                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(PRINCIPAL, null, PRINCIPAL.getAuthorities()))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.productCode").value("PRO_SIX_MONTH"));
    }

    @Test
    void cancelPassesAuthenticatedOwnerToService() throws Exception {
        given(managementService.cancel(USER_ID, SUBSCRIPTION_ID)).willReturn(SubscriptionManagementResponse.empty());

        mockMvc.perform(post("/api/v1/user/billing/subscriptions/{id}/cancel", SUBSCRIPTION_ID)
                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(PRINCIPAL, null, PRINCIPAL.getAuthorities()))))
                .andExpect(status().isOk());
        Mockito.verify(managementService).cancel(USER_ID, SUBSCRIPTION_ID);
    }

    @Test
    void refundRequiresExpectedAmountAndPassesAuthenticatedOwner() throws Exception {
        given(managementService.requestRefund(USER_ID, SUBSCRIPTION_ID, 6900L))
                .willReturn(SubscriptionManagementResponse.empty());

        mockMvc.perform(post("/api/v1/user/billing/subscriptions/{id}/refund", SUBSCRIPTION_ID)
                        .with(SecurityMockMvcRequestPostProcessors.authentication(
                                new UsernamePasswordAuthenticationToken(PRINCIPAL, null, PRINCIPAL.getAuthorities())))
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedAmountKrw\":6900}"))
                .andExpect(status().isOk());
        Mockito.verify(managementService).requestRefund(USER_ID, SUBSCRIPTION_ID, 6900L);
    }
}
