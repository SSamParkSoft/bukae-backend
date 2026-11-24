package com.java.bukae.monitoring.controller;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.monitoring.dto.response.ApiMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.GpuMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.MonitoringStatus;
import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.dto.response.PrometheusStatusResponse;
import com.java.bukae.monitoring.dto.response.TemporalMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.WorkerMonitoringStatusResponse;
import com.java.bukae.monitoring.service.AdminMonitoringPageAccessService;
import com.java.bukae.monitoring.service.MonitoringGrafanaLinkBuilder;
import com.java.bukae.monitoring.service.MonitoringSummaryService;
import com.java.bukae.security.admin.AdminCookieAccessService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import com.java.bukae.user.controller.AdminProGiftController;
import com.java.bukae.user.dto.plan.ProGiftGrantRequest;
import com.java.bukae.user.dto.plan.ProGiftGrantResponse;
import com.java.bukae.user.service.plan.ProGiftGrantService;
import io.github.bucket4j.Bucket;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.Date;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(controllers = {AdminMonitoringPageController.class, AdminSwaggerController.class, AdminProGiftController.class})
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000",
        "app.jwt.secret=jwt-test-secret-012345678901234567890",
        "app.jwt.issuer=https://issuer.example.test",
        "app.jwt.audience=bukae-api"
})
class AdminMonitoringPageSecurityTest {
    private static final String PRO_GIFT_API = "/api/v1/admin/pro-gifts";
    private static final String PRO_GIFT_EMAIL = "gift@example.test";

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private AdminMonitoringPageAccessService accessService;
    @MockitoBean
    private AdminCookieAccessService adminCookieAccessService;
    @MockitoBean
    private MonitoringSummaryService monitoringSummaryService;
    @MockitoBean
    private MonitoringGrafanaLinkBuilder grafanaLinkBuilder;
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
    private org.springframework.security.oauth2.client.registration.ClientRegistrationRepository clientRegistrationRepository;
    @MockitoBean
    private RateLimitConfig rateLimitConfig;
    @MockitoBean
    private com.java.bukae.security.jwt.UserAccessTokenValidator userAccessTokenValidator;
    @MockitoBean
    private SlackWebhookService slackWebhookService;
    @MockitoBean
    private ProGiftGrantService proGiftGrantService;

    @BeforeEach
    void setUp() throws Exception {
        Bucket mockBucket = Mockito.mock(Bucket.class);
        given(mockBucket.tryConsume(1)).willReturn(true);
        given(rateLimitConfig.resolveBucket()).willReturn(mockBucket);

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
    @DisplayName("관리자 모니터링 HTML은 SecurityFilterChain 통과 후 컨트롤러에서 관리자 세션을 검증한다")
    void monitoringPage_shouldPassSecurityFilterAndReturnHtmlForAdminCookie() throws Exception {
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());

        mockMvc.perform(get("/admin/monitoring")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }

    @Test
    @DisplayName("관리자 모니터링 summary도 SecurityFilterChain 통과 후 컨트롤러에서 관리자 세션을 검증한다")
    void monitoringSummary_shouldPassSecurityFilterAndReturnJsonForAdminCookie() throws Exception {
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());
        given(monitoringSummaryService.getSummary()).willReturn(summary());

        mockMvc.perform(get("/admin/monitoring/summary")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("HEALTHY"))
                .andExpect(jsonPath("$.api.status").value("HEALTHY"));
    }

    @Test
    @DisplayName("Grafana deep link도 SecurityFilterChain 통과 후 컨트롤러에서 관리자 세션을 검증한다")
    void grafanaDeepLink_shouldPassSecurityFilterAndReturnRedirectForAdminCookie() throws Exception {
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());
        given(grafanaLinkBuilder.uriForPreset("api-errors"))
                .willReturn(Optional.of(URI.create("http://127.0.0.1:3000/explore")));

        mockMvc.perform(get("/admin/monitoring/grafana/api-errors")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isFound());
    }

    @Test
    @DisplayName("관리자 모니터링 HTML은 refresh session이 없으면 컨트롤러에서 401을 반환한다")
    void monitoringPage_shouldReturn401ForMissingRefreshSession() throws Exception {
        given(accessService.verifyRefreshSession(""))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.unauthenticated());

        mockMvc.perform(get("/admin/monitoring"))
                .andExpect(status().isUnauthorized())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML));
    }

    @Test
    @DisplayName("관리자 모니터링 summary는 일반 사용자 refresh session이면 컨트롤러에서 403을 반환한다")
    void monitoringSummary_shouldReturn403ForNonAdminRefreshSession() throws Exception {
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.forbidden());

        mockMvc.perform(get("/admin/monitoring/summary")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("관리자 Swagger 진입점은 refresh session이 없으면 401을 반환한다")
    void adminSwagger_shouldReturn401ForMissingRefreshSession() throws Exception {
        mockMvc.perform(get("/admin/swagger"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("관리자 Swagger 진입점은 일반 사용자 refresh session이면 403을 반환한다")
    void adminSwagger_shouldReturn403ForNonAdminRefreshSession() throws Exception {
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.forbidden(java.util.UUID.randomUUID()));

        mockMvc.perform(get("/admin/swagger")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("관리자 Swagger 진입점은 관리자 refresh session이면 Swagger UI로 리다이렉트한다")
    void adminSwagger_shouldRedirectForAdminRefreshSession() throws Exception {
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.allowed(java.util.UUID.randomUUID()));

        mockMvc.perform(get("/admin/swagger")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    @DisplayName("OpenAPI JSON 경로는 refresh session이 없으면 401을 반환한다")
    void apiDocs_shouldReturn401ForMissingRefreshSession() throws Exception {
        mockMvc.perform(get("/v3/api-docs"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("OpenAPI JSON 경로는 일반 사용자 refresh session이면 403을 반환한다")
    void apiDocs_shouldReturn403ForNonAdminRefreshSession() throws Exception {
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.forbidden(java.util.UUID.randomUUID()));

        mockMvc.perform(get("/v3/api-docs")
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isForbidden());
    }

    @Test
    void proGiftRequiresBearerEvenWhenAdminRefreshCookieOpensSwagger() throws Exception {
        given(adminCookieAccessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminCookieAccessService.AdminCookieAccess.allowed(UUID.randomUUID()));

        mockMvc.perform(post(PRO_GIFT_API).contentType(MediaType.APPLICATION_JSON)
                        .content(giftBody(UUID.randomUUID()))
                        .cookie(new Cookie("refresh_token", "refresh-token")))
                .andExpect(status().isUnauthorized());

        verifyNoInteractions(proGiftGrantService);
    }

    @Test
    void proGiftRejectsNonAdminBearer() throws Exception {
        mockMvc.perform(post(PRO_GIFT_API).contentType(MediaType.APPLICATION_JSON)
                        .content(giftBody(UUID.randomUUID()))
                        .header("Authorization", bearer(UUID.randomUUID(), "ROLE_USER")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(proGiftGrantService);
    }

    @Test
    void proGiftValidatesRequestAndTakesActorFromAdminBearer() throws Exception {
        UUID actor = UUID.randomUUID();
        UUID requestId = UUID.randomUUID();
        UUID target = UUID.randomUUID();
        String bearer = bearer(actor, "ROLE_ADMIN");
        OffsetDateTime startsAt = OffsetDateTime.parse("2026-05-16T17:00:00+09:00");
        given(proGiftGrantService.grant(actor, new ProGiftGrantRequest(PRO_GIFT_EMAIL, requestId)))
                .willReturn(new ProGiftGrantResponse(requestId, target, PRO_GIFT_EMAIL, startsAt, startsAt.plusMonths(1)));

        for (String invalidBody : List.of("{}", giftBody("not-a-uuid"))) {
            mockMvc.perform(post(PRO_GIFT_API).contentType(MediaType.APPLICATION_JSON)
                            .content(invalidBody).header("Authorization", bearer))
                    .andExpect(status().isBadRequest());
        }
        verifyNoInteractions(proGiftGrantService);

        mockMvc.perform(post(PRO_GIFT_API).contentType(MediaType.APPLICATION_JSON)
                        .content(giftBody(requestId)).header("Authorization", bearer))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requestId").value(requestId.toString()))
                .andExpect(jsonPath("$.userId").value(target.toString()))
                .andExpect(jsonPath("$.email").value(PRO_GIFT_EMAIL))
                .andExpect(jsonPath("$.startsAt").value("2026-05-16T17:00:00+09:00"))
                .andExpect(jsonPath("$.endsAt").value("2026-06-16T17:00:00+09:00"));
    }

    private static String giftBody(Object requestId) {
        return """
                {"email":"%s","requestId":"%s"}
                """.formatted(PRO_GIFT_EMAIL, requestId);
    }

    private String bearer(UUID actor, String role) {
        given(userAccessTokenValidator.validate(any())).willReturn(OAuth2TokenValidatorResult.success());
        Instant now = Instant.now();
        return "Bearer " + Jwts.builder()
                .issuer("https://issuer.example.test")
                .subject(actor.toString())
                .audience().add("bukae-api").and()
                .issuedAt(Date.from(now))
                .expiration(Date.from(now.plusSeconds(60)))
                .claim("roles", List.of(role))
                .signWith(Keys.hmacShaKeyFor("jwt-test-secret-012345678901234567890".getBytes(StandardCharsets.UTF_8)),
                        Jwts.SIG.HS256)
                .compact();
    }

    private MonitoringSummaryResponse summary() {
        return new MonitoringSummaryResponse(
                OffsetDateTime.parse("2026-05-16T17:00:00+09:00"),
                MonitoringStatus.HEALTHY,
                new PrometheusStatusResponse(MonitoringStatus.HEALTHY, "ok"),
                new ApiMonitoringStatusResponse(MonitoringStatus.HEALTHY, "ok", 1.0, 0.0, 100.0),
                new GpuMonitoringStatusResponse(MonitoringStatus.HEALTHY, "ok", true, true, 10.0, 20.0, 60.0),
                new WorkerMonitoringStatusResponse(MonitoringStatus.HEALTHY, "ok", true, 1.0),
                new TemporalMonitoringStatusResponse(MonitoringStatus.HEALTHY, "ok", true));
    }
}
