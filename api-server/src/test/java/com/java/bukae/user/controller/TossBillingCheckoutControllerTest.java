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
import com.java.bukae.user.dto.billing.BillingCheckoutSessionResponse;
import com.java.bukae.user.dto.billing.BillingCheckoutStatusResponse;
import com.java.bukae.user.dto.billing.OneTimePaymentConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.service.billing.BillingCheckoutService;
import com.java.bukae.user.service.billing.TopUpPaymentConfirmationService;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import java.time.Instant;
import java.util.Collections;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(TossBillingCheckoutController.class)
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
class TossBillingCheckoutControllerTest {
    private static final UUID USER_ID = UUID.fromString("6e9d7e31-4fd0-4d77-bf20-9f22d11fd9e7");
    private static final UUID SESSION_ID = UUID.fromString("8f2a1fc6-6db0-45fd-82b5-688478d01a48");
    private static final String IDEMPOTENCY_KEY = "checkout-key-1";
    private static final UserPrincipal PRINCIPAL = UserPrincipal.createFromToken(
            USER_ID, "billing@test.com", Collections.emptyList());

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BillingCheckoutService checkoutService;
    @MockitoBean
    private TopUpPaymentConfirmationService topUpPaymentConfirmationService;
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
    void rejectsUnauthenticatedCreateAndDoesNotCallService() throws Exception {
        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions")
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType("application/json")
                        .content("{\"productCode\":\"PRO_MONTHLY\"}"))
                .andExpect(status().isUnauthorized());

        Mockito.verifyNoInteractions(checkoutService);
    }

    @Test
    void createsCheckoutSessionWithClientContract() throws Exception {
        given(checkoutService.createSession(USER_ID, BillingProductCode.PRO_MONTHLY, IDEMPOTENCY_KEY))
                .willReturn(new BillingCheckoutSessionResponse(
                        SESSION_ID, "TOSS", BillingFlow.BILLING_AUTH, "test-client-key", "bukae_c_customer",
                        "bukae_order_123", "Bukae Pro 월간", 13_800L, "KRW",
                        "https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + SESSION_ID,
                        "https://sandbox.bukae.app/billing/toss/fail?checkoutSessionId=" + SESSION_ID,
                        Instant.parse("2026-07-22T00:30:00Z")));

        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions")
                        .with(authenticated())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType("application/json")
                        .content("{\"productCode\":\"PRO_MONTHLY\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.checkoutSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.provider").value("TOSS"))
                .andExpect(jsonPath("$.flow").value("BILLING_AUTH"))
                .andExpect(jsonPath("$.clientKey").value("test-client-key"))
                .andExpect(jsonPath("$.orderId").value("bukae_order_123"))
                .andExpect(jsonPath("$.orderName").value("Bukae Pro 월간"))
                .andExpect(jsonPath("$.amount").value(13_800))
                .andExpect(jsonPath("$.currency").value("KRW"))
                .andExpect(jsonPath("$.successUrl").value(
                        "https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + SESSION_ID))
                .andExpect(jsonPath("$.failUrl").value(
                        "https://sandbox.bukae.app/billing/toss/fail?checkoutSessionId=" + SESSION_ID))
                .andExpect(jsonPath("$.expiresAt").value("2026-07-22T00:30:00Z"));
    }

    @Test
    void getsOwnerScopedCheckoutStatus() throws Exception {
        given(checkoutService.getSession(USER_ID, SESSION_ID)).willReturn(new BillingCheckoutStatusResponse(
                SESSION_ID, "TOSS", BillingFlow.BILLING_AUTH, BillingCheckoutStatus.CREATED,
                "test-client-key", "bukae_c_customer", "bukae_order_123", "Bukae Pro 월간", 13_800L,
                "KRW", "https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + SESSION_ID,
                "https://sandbox.bukae.app/billing/toss/fail?checkoutSessionId=" + SESSION_ID,
                Instant.parse("2026-07-22T00:30:00Z"), null));

        mockMvc.perform(get("/api/v1/user/billing/checkout-sessions/{id}", SESSION_ID)
                        .with(authenticated()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkoutSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.status").value("CREATED"))
                .andExpect(jsonPath("$.orderId").value("bukae_order_123"));
    }

    @Test
    void confirmsTopUpPaymentThroughDedicatedEndpoint() throws Exception {
        given(topUpPaymentConfirmationService.confirm(eq(USER_ID), any(OneTimePaymentConfirmRequest.class)))
                .willReturn(new TossBillingAuthorizationConfirmResponse(
                        SESSION_ID, "PAID", UUID.randomUUID(), null, 7_000L));

        mockMvc.perform(post("/api/v1/user/billing/toss/payments/confirm")
                        .with(authenticated())
                        .contentType("application/json")
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID
                                + "\",\"paymentKey\":\"payment-key\",\"orderId\":\"bukae_order_123\",\"amount\":10000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PAID"))
                .andExpect(jsonPath("$.grantedCredits").value(7000));
    }

    @Test
    void createsTopUpCheckoutPayload() throws Exception {
        given(checkoutService.createSession(USER_ID, BillingProductCode.TOP_UP_7000, IDEMPOTENCY_KEY))
                .willReturn(new BillingCheckoutSessionResponse(
                        SESSION_ID, "TOSS", BillingFlow.ONE_TIME_PAYMENT, "test-client-key", "bukae_c_customer",
                        "bukae_topup_order", "Bukae Pro 크레딧 7,000 충전", 10_000L, "KRW",
                        "https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + SESSION_ID,
                        "https://sandbox.bukae.app/billing/toss/fail?checkoutSessionId=" + SESSION_ID,
                        Instant.parse("2026-07-22T00:30:00Z")));

        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions")
                        .with(authenticated())
                        .header("Idempotency-Key", IDEMPOTENCY_KEY)
                        .contentType("application/json")
                        .content("{\"productCode\":\"TOP_UP_7000\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.flow").value("ONE_TIME_PAYMENT"))
                .andExpect(jsonPath("$.amount").value(10000))
                .andExpect(jsonPath("$.successUrl").value(
                        "https://sandbox.bukae.app/billing/toss/success?checkoutSessionId=" + SESSION_ID));
    }

    @Test
    void validatesProductCodeAndIdempotencyHeader() throws Exception {
        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions")
                        .with(authenticated())
                        .header("Idempotency-Key", " ")
                        .contentType("application/json")
                        .content("{\"productCode\":null}"))
                .andExpect(status().isBadRequest());
    }

    private RequestPostProcessor authenticated() {
        return authentication(new UsernamePasswordAuthenticationToken(
                PRINCIPAL, null, PRINCIPAL.getAuthorities()));
    }
}
