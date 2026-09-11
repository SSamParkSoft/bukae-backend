package com.java.bukae.user.controller;

import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.exception.BusinessException;
import com.java.bukae.exception.ErrorCode;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.dto.billing.BillingTransactionDetailResponse;
import com.java.bukae.user.dto.billing.BillingTransactionPageResponse;
import com.java.bukae.user.dto.billing.BillingTransactionSummaryResponse;
import com.java.bukae.user.dto.billing.BillingRefundStatus;
import com.java.bukae.user.entity.billing.PaymentTransactionStatus;
import com.java.bukae.user.entity.billing.BillingProductCode;
import com.java.bukae.user.entity.subscription.ProductCode;
import com.java.bukae.user.service.billing.BillingTransactionQueryService;
import com.java.bukae.user.service.purchase.TopUpRefundApplicationService;
import com.java.bukae.user.service.purchase.TopUpRefundQuoteService;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.hamcrest.Matchers;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDateTime;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.http.MediaType.APPLICATION_JSON;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(BillingHistoryController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.billing.purchase-enabled=false",
        "app.billing.payment-adapter=disabled"
})
class BillingHistoryControllerTest {
    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private BillingTransactionQueryService queryService;
    @MockitoBean private TopUpRefundQuoteService topUpRefundQuoteService;
    @MockitoBean private TopUpRefundApplicationService topUpRefundApplicationService;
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

    private UserPrincipal principal;

    @BeforeEach
    void setUp() throws Exception {
        Bucket bucket = Mockito.mock(Bucket.class);
        given(bucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(bucket);
        principal = UserPrincipal.createFromToken(UUID.randomUUID(), "billing@test.com", Collections.emptyList());

        willAnswer(invocation -> {
            HttpServletResponse response = invocation.getArgument(1);
            response.sendError(HttpServletResponse.SC_UNAUTHORIZED);
            return null;
        }).given(jwtAuthenticationEntryPoint).commence(any(), any(), any());
    }

    @Test
    void rejectsUnauthenticatedTransactionListWithoutCallingQueryService() throws Exception {
        mockMvc.perform(get("/api/v1/user/billing/transactions"))
                .andExpect(status().isUnauthorized());

        Mockito.verifyNoInteractions(queryService);
    }

    @Test
    void rejectsUnauthenticatedTransactionDetailWithoutCallingQueryService() throws Exception {
        mockMvc.perform(get("/api/v1/user/billing/transactions/{id}", UUID.randomUUID()))
                .andExpect(status().isUnauthorized());

        Mockito.verifyNoInteractions(queryService);
    }

    @Test
    void returnsAuthenticatedTransactionListEvenWhenPurchaseIsDisabled() throws Exception {
        UUID transactionId = UUID.randomUUID();
        BillingTransactionSummaryResponse item = new BillingTransactionSummaryResponse(
                transactionId, BillingProductCode.PRO_MONTHLY, PaymentTransactionStatus.PAID,
                13_800L, "KRW", LocalDateTime.of(2026, 7, 15, 12, 30),
                LocalDateTime.of(2026, 7, 15, 12, 29), true);
        given(queryService.getTransactions(principal.getId(), 0, 20))
                .willReturn(new BillingTransactionPageResponse(List.of(item), 0, 20, 1, 1, false, false));

        mockMvc.perform(authenticated(get("/api/v1/user/billing/transactions")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].paymentTransactionId").value(transactionId.toString()))
                .andExpect(jsonPath("$.items[0].testPayment").value(true))
                .andExpect(jsonPath("$.items[0].currency").value("KRW"));
    }

    @Test
    void returnsTransactionDetail() throws Exception {
        UUID transactionId = UUID.randomUUID();
        BillingTransactionDetailResponse detail = new BillingTransactionDetailResponse(
                transactionId, "BKA-12345678", BillingProductCode.PRO_MONTHLY, PaymentTransactionStatus.PAID,
                13_800L, "KRW", LocalDateTime.of(2026, 7, 15, 12, 30),
                LocalDateTime.of(2026, 7, 15, 12, 29), LocalDateTime.of(2026, 7, 15, 12, 30),
                LocalDateTime.of(2026, 7, 15, 12, 30), LocalDateTime.of(2026, 8, 15, 12, 30),
                0L, 13_800L, BillingRefundStatus.NONE, true, null);
        given(queryService.getTransaction(principal.getId(), transactionId)).willReturn(detail);

        mockMvc.perform(authenticated(get("/api/v1/user/billing/transactions/{id}", transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.displayReference").value("BKA-12345678"))
                .andExpect(jsonPath("$.receiptUrl").value(Matchers.nullValue()));
    }

    @Test
    void hidesForeignTransactionAsNotFound() throws Exception {
        UUID transactionId = UUID.randomUUID();
        given(queryService.getTransaction(principal.getId(), transactionId))
                .willThrow(new BusinessException(ErrorCode.NOT_FOUND));

        mockMvc.perform(authenticated(get("/api/v1/user/billing/transactions/{id}", transactionId)))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsOneTimeRefundQuoteForAuthenticatedOwner() throws Exception {
        UUID transactionId = UUID.randomUUID();
        given(topUpRefundQuoteService.quote(principal.getId(), transactionId))
                .willReturn(new com.java.bukae.user.dto.billing.TopUpRefundQuoteResponse(true, 9_900L, null));

        mockMvc.perform(authenticated(get("/api/v1/user/billing/transactions/{id}/refund-quote", transactionId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.eligible").value(true))
                .andExpect(jsonPath("$.amountKrw").value(9_900));
    }

    @Test
    void acceptsOnlyExpectedAmountAndRefreshesRefundedDetail() throws Exception {
        UUID transactionId = UUID.randomUUID();
        BillingTransactionDetailResponse detail = new BillingTransactionDetailResponse(
                transactionId, "BKA-12345678", BillingProductCode.SERVICE_PASS_7000,
                PaymentTransactionStatus.REFUNDED, 9_900L, "KRW", null,
                LocalDateTime.of(2026, 7, 15, 12, 29), LocalDateTime.of(2026, 7, 15, 12, 30),
                null, null, 9_900L, 0L, BillingRefundStatus.COMPLETED, false, null);
        given(queryService.getTransaction(principal.getId(), transactionId)).willReturn(detail);

        mockMvc.perform(authenticated(post("/api/v1/user/billing/transactions/{id}/refund", transactionId))
                        .contentType(APPLICATION_JSON)
                        .content("{\"expectedAmountKrw\":9900}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("REFUNDED"));

        Mockito.verify(topUpRefundApplicationService).requestRefund(principal.getId(), transactionId, 9_900L);
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder authenticated(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
        return request.with(SecurityMockMvcRequestPostProcessors.authentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())));
    }
}
