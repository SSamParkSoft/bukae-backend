package com.java.bukae.user.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.UserAccessTokenValidator;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.dto.billing.BillingCheckoutSessionResponse;
import com.java.bukae.user.dto.billing.BillingCheckoutStatusResponse;
import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.dto.billing.OneTimePaymentConfirmRequest;
import com.java.bukae.user.dto.billing.SubscriptionManagementResponse;
import com.java.bukae.user.dto.billing.SubscriptionRefundQuoteResponse;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmRequest;
import com.java.bukae.user.dto.billing.TossBillingAuthorizationConfirmResponse;
import com.java.bukae.user.entity.billing.BillingCheckoutStatus;
import com.java.bukae.user.entity.billing.BillingFlow;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.entity.subscription.SubscriptionStatus;
import com.java.bukae.user.service.billing.BillingCheckoutService;
import com.java.bukae.user.service.billing.SubscriptionManagementService;
import com.java.bukae.user.service.billing.TopUpPaymentConfirmationService;
import com.java.bukae.user.service.billing.TossBillingAuthorizationConfirmService;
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
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({
        TossBillingCheckoutController.class,
        TossBillingAuthorizationController.class,
        SubscriptionManagementController.class
})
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
    private static final UUID TRANSACTION_ID = UUID.randomUUID();
    private static final UUID SUBSCRIPTION_ID = UUID.randomUUID();
    private static final UserPrincipal PRINCIPAL = UserPrincipal.createFromToken(
            USER_ID, "contract@test.com", Collections.singleton(new SimpleGrantedAuthority("ROLE_USER")));

    @Autowired private MockMvc mockMvc;
    @MockitoBean private BillingCheckoutService checkoutService;
    @MockitoBean private TopUpPaymentConfirmationService topUpPaymentConfirmationService;
    @MockitoBean private TossBillingAuthorizationConfirmService authorizationConfirmService;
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
    @MockitoBean private UserAccessTokenValidator userAccessTokenValidator;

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
    void checkoutCreateLocksProductFlowAndAmountContract(BillingProductCode product) throws Exception {
        String idempotencyKey = "contract-" + product.name();
        given(checkoutService.createSession(USER_ID, product, idempotencyKey))
                .willReturn(checkoutResponse(product));

        mockMvc.perform(post("/api/v1/user/billing/checkout-sessions")
                        .with(authenticatedPrincipal())
                        .header("Idempotency-Key", idempotencyKey)
                        .contentType(APPLICATION_JSON)
                        .content("{\"productCode\":\"" + product.name() + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.checkoutSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.provider").value("TOSS"))
                .andExpect(jsonPath("$.flow").value(product == BillingProductCode.TOP_UP_7000
                        ? "ONE_TIME_PAYMENT" : "BILLING_AUTH"))
                .andExpect(jsonPath("$.amount").value(amount(product)))
                .andExpect(jsonPath("$.currency").value("KRW"))
                .andExpect(jsonPath("$.successUrl").value("https://client.example.test/billing/success?checkoutSessionId=" + SESSION_ID))
                .andExpect(jsonPath("$.failUrl").value("https://client.example.test/billing/fail?checkoutSessionId=" + SESSION_ID))
                .andExpect(jsonPath("$.expiresAt").value("2026-07-23T07:30:00Z"));
        Mockito.verify(checkoutService).createSession(USER_ID, product, idempotencyKey);
    }

    @Test
    void billingAuthorizationFailureIsSafeAndIdsAreNullable() throws Exception {
        given(authorizationConfirmService.confirm(eq(USER_ID), any()))
                .willReturn(new TossBillingAuthorizationConfirmResponse(
                        SESSION_ID, "FAILED", null, null, 0L));

        mockMvc.perform(post("/api/v1/user/billing/toss/billing-authorizations/confirm")
                        .with(authenticatedPrincipal())
                        .contentType(APPLICATION_JSON)
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID
                                + "\",\"authKey\":\"auth-redacted\",\"customerKey\":\"customer-redacted\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.paymentTransactionId").value(nullValue()))
                .andExpect(jsonPath("$.subscriptionId").value(nullValue()))
                .andExpect(jsonPath("$.grantedCredits").value(0));
    }

    @Test
    void topUpPaymentReviewIsSafeAndSubscriptionIdIsNullable() throws Exception {
        given(topUpPaymentConfirmationService.confirm(eq(USER_ID), any()))
                .willReturn(new TossBillingAuthorizationConfirmResponse(
                        SESSION_ID, "REVIEW_REQUIRED", TRANSACTION_ID, null, 0L));

        mockMvc.perform(post("/api/v1/user/billing/toss/payments/confirm")
                        .with(authenticatedPrincipal())
                        .contentType(APPLICATION_JSON)
                        .content("{\"checkoutSessionId\":\"" + SESSION_ID
                                + "\",\"paymentKey\":\"payment-redacted\",\"orderId\":\"order-contract\",\"amount\":10000}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.paymentTransactionId").value(TRANSACTION_ID.toString()))
                .andExpect(jsonPath("$.subscriptionId").value(nullValue()))
                .andExpect(jsonPath("$.grantedCredits").value(0));
    }

    @Test
    void checkoutStatusExposesNullableFailureCodeAndStableFields() throws Exception {
        given(checkoutService.getSession(USER_ID, SESSION_ID)).willReturn(new BillingCheckoutStatusResponse(
                SESSION_ID, "TOSS", BillingFlow.BILLING_AUTH, BillingCheckoutStatus.AUTHENTICATED,
                "client-key", "customer-key", "order-contract", "Bukae Pro 월간", 13800,
                "KRW", "https://client.example.test/billing/success?checkoutSessionId=" + SESSION_ID,
                "https://client.example.test/billing/fail?checkoutSessionId=" + SESSION_ID,
                Instant.parse("2026-07-23T07:30:00Z"), null));

        mockMvc.perform(get("/api/v1/user/billing/checkout-sessions/{id}", SESSION_ID)
                        .with(authenticatedPrincipal()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.checkoutSessionId").value(SESSION_ID.toString()))
                .andExpect(jsonPath("$.status").value("AUTHENTICATED"))
                .andExpect(jsonPath("$.amount").value(13800))
                .andExpect(jsonPath("$.failureCode").value(nullValue()));
    }

    @Test
    void subscriptionManagementLocksProductCancellationRefundAndNullablePaymentMethod() throws Exception {
        LocalDateTime requestedAt = LocalDateTime.of(2026, 7, 23, 16, 0);
        given(managementService.current(USER_ID)).willReturn(new SubscriptionManagementResponse(
                SUBSCRIPTION_ID, ProductCode.PRO_SIX_MONTH, SubscriptionStatus.CANCEL_SCHEDULED,
                LocalDateTime.of(2026, 12, 23, 16, 0), null, true, requestedAt,
                LocalDateTime.of(2026, 12, 23, 16, 0), null,
                new SubscriptionManagementResponse.RefundSummary(
                        6900L, BillingRefundStatus.REVIEW_REQUIRED, "PROVIDER_RECONCILIATION_REQUIRED"),
                true));

        mockMvc.perform(get("/api/v1/user/billing/subscription")
                        .with(authenticatedPrincipal()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.subscriptionId").value(SUBSCRIPTION_ID.toString()))
                .andExpect(jsonPath("$.productCode").value("PRO_SIX_MONTH"))
                .andExpect(jsonPath("$.nextBillingAt").value(nullValue()))
                .andExpect(jsonPath("$.cancellationScheduled").value(true))
                .andExpect(jsonPath("$.refund.amountKrw").value(6900))
                .andExpect(jsonPath("$.refund.status").value("REVIEW_REQUIRED"))
                .andExpect(jsonPath("$.paymentMethod").value(nullValue()));
    }

    @Test
    void noSubscriptionIsExplicitNoContent() throws Exception {
        given(managementService.current(USER_ID)).willReturn(null);

        mockMvc.perform(get("/api/v1/user/billing/subscription")
                        .with(authenticatedPrincipal()))
                .andExpect(status().isNoContent());
    }

    @Test
    void refundQuoteExposesReadOnlyEligibilityContract() throws Exception {
        given(refundQuoteService.quote(USER_ID, SUBSCRIPTION_ID))
                .willReturn(new SubscriptionRefundQuoteResponse(false, 0L, "NO_REFUNDABLE_PERIODS"));

        mockMvc.perform(get("/api/v1/user/billing/subscriptions/{id}/refund-quote", SUBSCRIPTION_ID)
                        .with(authenticatedPrincipal()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(false))
                .andExpect(jsonPath("$.amountKrw").value(0))
                .andExpect(jsonPath("$.reason").value("NO_REFUNDABLE_PERIODS"));
        Mockito.verify(refundQuoteService).quote(USER_ID, SUBSCRIPTION_ID);
    }

    private RequestPostProcessor authenticatedPrincipal() {
        return authentication(new UsernamePasswordAuthenticationToken(
                PRINCIPAL, null, PRINCIPAL.getAuthorities()));
    }

    private static BillingCheckoutSessionResponse checkoutResponse(BillingProductCode product) {
        return new BillingCheckoutSessionResponse(
                SESSION_ID, "TOSS",
                product == BillingProductCode.TOP_UP_7000 ? BillingFlow.ONE_TIME_PAYMENT : BillingFlow.BILLING_AUTH,
                "client-key", "customer-key", "order-contract-" + product.name(),
                product == BillingProductCode.TOP_UP_7000 ? "Bukae 크레딧 충전" : "Bukae Pro",
                amount(product), "KRW",
                "https://client.example.test/billing/success?checkoutSessionId=" + SESSION_ID,
                "https://client.example.test/billing/fail?checkoutSessionId=" + SESSION_ID,
                Instant.parse("2026-07-23T07:30:00Z"));
    }

    private static long amount(BillingProductCode product) {
        return switch (product) {
            case PRO_MONTHLY -> 13_800L;
            case PRO_SIX_MONTH -> 41_400L;
            case TOP_UP_7000 -> 10_000L;
        };
    }
}
