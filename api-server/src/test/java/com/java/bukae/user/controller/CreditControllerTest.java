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
import com.java.bukae.user.dto.credit.CreditQuoteResponse;
import com.java.bukae.user.dto.credit.CreditAccountResponse;
import com.java.bukae.user.dto.credit.CreditResponse;
import com.java.bukae.user.service.credit.CreditOperation;
import com.java.bukae.user.service.credit.CreditAccountQueryService;
import com.java.bukae.user.service.credit.CreditQuoteService;
import com.java.bukae.user.service.credit.CreditService;
import com.java.bukae.user.service.credit.CreditTier;
import io.github.bucket4j.Bucket;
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

import java.util.Collections;
import java.util.UUID;

import static org.mockito.BDDMockito.given;
import static org.hamcrest.Matchers.nullValue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(CreditController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class CreditControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private CreditService creditService;
    @MockitoBean
    private CreditQuoteService creditQuoteService;
    @MockitoBean
    private CreditAccountQueryService creditAccountQueryService;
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
    private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;
    @MockitoBean
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;

    private UserPrincipal principal;

    @BeforeEach
    void setUp() {
        Bucket mockBucket = Mockito.mock(Bucket.class);
        given(mockBucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);
        principal = UserPrincipal.createFromToken(
                UUID.randomUUID(),
                "user@test.com",
                Collections.emptyList());
    }

    @Test
    void getBalance_shouldNotExposeDeprecatedPlanTotal() throws Exception {
        given(creditService.getSummary(principal.getId())).willReturn(CreditResponse.builder()
                .balance(3_000L)
                .planName("beta")
                .membershipState(com.java.bukae.user.service.subscription.CurrentSubscriptionState.BETA)
                .build());

        mockMvc.perform(authenticated(get("/api/v1/user/credit/balance")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(3_000L))
                .andExpect(jsonPath("$.planName").value("beta"))
                .andExpect(jsonPath("$.membershipState").value("BETA"))
                .andExpect(jsonPath("$.planTotal").doesNotExist());
    }

    @Test
    void getAccount_shouldReturnAuthenticatedProjectionWithoutLedger() throws Exception {
        given(creditAccountQueryService.getAccount(principal.getId())).willReturn(new CreditAccountResponse(
                3_000L,
                "beta",
                false,
                new CreditAccountResponse.TopUpEligibility(
                        false, CreditAccountResponse.TopUpEligibilityReason.PURCHASE_DISABLED),
                null,
                null,
                new CreditAccountResponse.BucketTotals(
                        new CreditAccountResponse.BucketAmounts(3_000L, 0L, 0L),
                        new CreditAccountResponse.BucketAmounts(0L, 0L, 0L),
                        new CreditAccountResponse.BucketAmounts(0L, 0L, 0L)),
                null));

        mockMvc.perform(authenticated(get("/api/v1/user/credit/account")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(3_000L))
                .andExpect(jsonPath("$.planName").value("beta"))
                .andExpect(jsonPath("$.purchaseEnabled").value(false))
                .andExpect(jsonPath("$.topUpEligibility.reason").value("PURCHASE_DISABLED"))
                .andExpect(jsonPath("$.ledger").doesNotExist());
    }

    @Test
    void getQuote_shouldReturnServerCalculatedCredits() throws Exception {
        given(creditQuoteService.quote(CreditOperation.ANALYSIS, 61D))
                .willReturn(new CreditQuoteResponse(
                        CreditOperation.ANALYSIS,
                        61D,
                        CreditTier.TWO_MINUTE,
                        350L));

        mockMvc.perform(authenticated(get("/api/v1/user/credit/quote")
                        .queryParam("operation", "ANALYSIS")
                        .queryParam("durationSec", "61")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation").value("ANALYSIS"))
                .andExpect(jsonPath("$.durationSec").value(61D))
                .andExpect(jsonPath("$.tier").value("TWO_MINUTE"))
                .andExpect(jsonPath("$.requiredCredits").value(350L));
    }

    @Test
    void getAnalysisQuote_withoutDuration_shouldReturnMaximumReserveCost() throws Exception {
        given(creditQuoteService.quote(CreditOperation.ANALYSIS, null))
                .willReturn(new CreditQuoteResponse(
                        CreditOperation.ANALYSIS,
                        null,
                        CreditTier.THREE_MINUTE,
                        400L));

        mockMvc.perform(authenticated(get("/api/v1/user/credit/quote")
                        .queryParam("operation", "ANALYSIS")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.operation").value("ANALYSIS"))
                .andExpect(jsonPath("$.durationSec").value(nullValue()))
                .andExpect(jsonPath("$.tier").value("THREE_MINUTE"))
                .andExpect(jsonPath("$.requiredCredits").value(400L));
    }

    private org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder authenticated(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request) {
        return request.with(SecurityMockMvcRequestPostProcessors.authentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities())));
    }
}
