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
import com.java.bukae.user.dto.billing.*;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.service.billing.BillingCheckoutService;
import com.java.bukae.user.service.billing.SubscriptionManagementService;
import com.java.bukae.user.service.billing.TossBillingAuthorizationConfirmService;
import com.java.bukae.user.service.subscription.CurrentSubscriptionState;
import com.java.bukae.user.service.subscription.SubscriptionRefundQuoteService;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Collections;
import java.util.UUID;

import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({TossBillingCheckoutController.class, TossBillingAuthorizationController.class,
        SubscriptionManagementController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.billing.purchase-enabled=false",
        "app.billing.payment-adapter=disabled"
})
class TossBillingContractTest {
    private static final UUID USER_ID = UUID.randomUUID();
    private static final UUID SESSION_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final UserPrincipal PRINCIPAL = UserPrincipal.createFromToken(USER_ID, "contract@test.com",
            Collections.singleton(new SimpleGrantedAuthority("ROLE_USER")));

    @Autowired MockMvc mockMvc;
    @MockitoBean BillingCheckoutService checkoutService;
    @MockitoBean TossBillingAuthorizationConfirmService authorizationConfirmService;
    @MockitoBean SubscriptionManagementService managementService;
    @MockitoBean SubscriptionRefundQuoteService refundQuoteService;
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

    @ParameterizedTest
    @EnumSource(BillingProductCode.class)
    void checkoutProductsUseBillingAuthorizationAndUnlimitedPrices(BillingProductCode product) throws Exception {
        String key = "contract-" + product.name();
        given(checkoutService.createSession(USER_ID, product, key)).willReturn(checkoutResponse(product));

        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions").with(authenticated())
                        .header("Idempotency-Key", key).contentType(APPLICATION_JSON)
                        .content("{\"productCode\":\"" + product.name() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flow").value("BILLING_AUTH"))
                .andExpect(jsonPath("$.amount").value(amount(product)));
    }

    @Test
    void billingAuthorizationFailureKeepsNullableIdsAndHasNoCreditField() throws Exception {
        given(authorizationConfirmService.confirm(eq(USER_ID), any()))
                .willReturn(new TossBillingAuthorizationConfirmResponse(SESSION_ID, "FAILED", null, null));

        mockMvc.perform(post("/api/v1/user/billing/toss/billing-authorizations/confirm").with(authenticated())
                        .contentType(APPLICATION_JSON)
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID
                                + "\",\"authKey\":\"auth\",\"customerKey\":\"customer\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paymentTransactionId").value(nullValue()))
                .andExpect(jsonPath("$.subscriptionId").value(nullValue()))
                .andExpect(jsonPath("$.grantedCredits").doesNotExist());
    }

    @Test
    void currentSubscriptionExposesMembershipWithoutPeriodPayload() throws Exception {
        given(managementService.current(USER_ID)).willReturn(new SubscriptionManagementResponse(
                SUBSCRIPTION_ID, ProductCode.PRO_SIX_MONTH, SubscriptionStatus.ACTIVE,
                CurrentSubscriptionState.PRO, LocalDateTime.of(2027, 3, 15, 12, 0), null,
                false, null, null, null,
                new SubscriptionManagementResponse.RefundSummary(0L, BillingRefundStatus.NONE, null), false));

        mockMvc.perform(get("/api/v1/user/billing/subscription").with(authenticated()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.membershipState").value("PRO"))
                .andExpect(jsonPath("$.refund.amountKrw").value(0))
                .andExpect(jsonPath("$.currentPeriod").doesNotExist());
    }

    @Test
    void refundQuoteExposesFullUnusedAmount() throws Exception {
        given(refundQuoteService.quote(USER_ID, SUBSCRIPTION_ID))
                .willReturn(new SubscriptionRefundQuoteResponse(true, 59_400L, null));

        mockMvc.perform(get("/api/v1/user/billing/subscriptions/{id}/refund-quote", SUBSCRIPTION_ID)
                        .with(authenticated()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.amountKrw").value(59_400));
    }

    private RequestPostProcessor authenticated() {
        return authentication(new UsernamePasswordAuthenticationToken(PRINCIPAL, null, PRINCIPAL.getAuthorities()));
    }

    private static BillingCheckoutSessionResponse checkoutResponse(BillingProductCode product) {
        return new BillingCheckoutSessionResponse(SESSION_ID, "TOSS", BillingFlow.BILLING_AUTH,
                "client-key", "customer-key", "order-" + product.name(), "Bukae Pro", amount(product), "KRW",
                "https://client.example.test/billing/success?checkoutSessionId=" + SESSION_ID,
                "https://client.example.test/billing/fail?checkoutSessionId=" + SESSION_ID,
                Instant.parse("2026-09-15T07:30:00Z"));
    }

    private static long amount(BillingProductCode product) {
        return switch (product) {
            case PRO_MONTHLY -> 15_900L;
            case PRO_SIX_MONTH -> 59_400L;
        };
    }
}
