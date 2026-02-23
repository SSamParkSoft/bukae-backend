package com.java.bukae.affiliate.controller;

import com.java.bukae.affiliate.entity.CoupangReportType;
import com.java.bukae.affiliate.service.CoupangReportService;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.jwt.JwtAuthenticationFilter;
import com.java.bukae.security.jwt.JwtTokenProvider;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultHandlers.print;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * <h2>CoupangReportController 통합 테스트 (Zero-Env)</h2>
 * <p>
 * 서비스 로직은 모킹하고,
 * 컨트롤러의 URL / 파라미터 / Security / 서비스 위임을 검증한다.
 * </p>
 */
@WebMvcTest(CoupangReportController.class)
@Import({ SecurityConfig.class, JwtAuthenticationFilter.class })
@TestPropertySource(properties = {
                "spring.security.oauth2.client.registration.google.client-id=dummy",
                "spring.security.oauth2.client.registration.google.client-secret=dummy",
                "app.cors.allowed-origins=http://localhost:3000"
})
class CoupangReportControllerTest {

        @Autowired
        private MockMvc mockMvc;

        @MockitoBean
        private CoupangReportService reportService;

        @MockitoBean
        private com.java.bukae.config.RateLimitFilter rateLimitFilter;

        // --- Security Mocks ---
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
        private JwtTokenProvider jwtTokenProvider;

        @MockitoBean
        private com.java.bukae.common.notification.SlackWebhookService slackWebhookService;

        @Test
        @DisplayName("클릭 리포트 조회: 정상 요청 시 200 OK + CLICKS 타입 전달")
        void getClicks_shouldReturn200() throws Exception {
                performTest(
                                CoupangReportType.CLICKS,
                                "/api/v1/affiliate/coupang/reports/clicks");
        }

        @Test
        @DisplayName("주문 리포트 조회: 정상 요청 시 200 OK + ORDERS 타입 전달")
        void getOrders_shouldReturn200() throws Exception {
                performTest(
                                CoupangReportType.ORDERS,
                                "/api/v1/affiliate/coupang/reports/orders");
        }

        @Test
        @DisplayName("광고 실적 조회: 정상 요청 시 200 OK + ADS_COMMISSION 타입 전달")
        void getAdsCommission_shouldReturn200() throws Exception {
                performTest(
                                CoupangReportType.ADS_COMMISSION,
                                "/api/v1/affiliate/coupang/reports/ads/commission");
        }

        private void performTest(CoupangReportType type, String url) throws Exception {
                // 1️⃣ RateLimitFilter 체인 통과 처리
                doAnswer(invocation -> {
                        jakarta.servlet.FilterChain chain = invocation.getArgument(2);
                        chain.doFilter(invocation.getArgument(0), invocation.getArgument(1));
                        return null;
                }).when(rateLimitFilter).doFilter(any(), any(), any());

                UserPrincipal principal = UserPrincipal.createFromToken(
                                UUID.randomUUID(),
                                "a@b.c",
                                Collections.emptyList());

                // 2️⃣ 서비스 계층 모킹
                doReturn(List.of())
                                .when(reportService)
                                .fetch(eq(type), any(), any());

                // 3️⃣ 요청 수행
                mockMvc.perform(get(Objects.requireNonNull(url))
                                .param("startDate", "20250101")
                                .param("endDate", "20250102")
                                .with(SecurityMockMvcRequestPostProcessors.authentication(
                                                new UsernamePasswordAuthenticationToken(
                                                                principal,
                                                                null,
                                                                principal.getAuthorities()))))
                                .andDo(print())
                                .andExpect(status().isOk())
                                .andExpect(jsonPath("$").isArray());

                // 4️⃣ 서비스 호출 검증 (🔥 핵심)
                verify(reportService)
                                .fetch(eq(type), any(), any());
        }
}
