package com.java.bukae.monitoring.controller;

import com.java.bukae.common.notification.SlackWebhookService;
import com.java.bukae.config.RateLimitConfig;
import com.java.bukae.config.SecurityConfig;
import com.java.bukae.monitoring.dto.response.ApiMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.AdminFailureInvestigationResponse;
import com.java.bukae.monitoring.dto.response.GpuMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.MonitoringStatus;
import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.dto.response.PrometheusStatusResponse;
import com.java.bukae.monitoring.dto.response.TemporalMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.WorkerMonitoringStatusResponse;
import com.java.bukae.monitoring.service.AdminFailureInvestigationService;
import com.java.bukae.monitoring.service.MonitoringSummaryService;
import com.java.bukae.security.handler.OAuth2AuthenticationFailureHandler;
import com.java.bukae.security.handler.OAuth2AuthenticationSuccessHandler;
import com.java.bukae.security.jwt.JwtAccessDeniedHandler;
import com.java.bukae.security.jwt.JwtAuthenticationEntryPoint;
import com.java.bukae.security.oauth.CustomOAuth2UserService;
import com.java.bukae.security.principal.UserPrincipal;
import com.java.bukae.security.repository.HttpCookieOAuth2AuthorizationRequestRepository;
import io.github.bucket4j.Bucket;
import jakarta.servlet.http.HttpServletResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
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

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willAnswer;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(AdminMonitoringController.class)
@Import(SecurityConfig.class)
@TestPropertySource(properties = {
        "spring.security.oauth2.client.registration.google.client-id=dummy",
        "spring.security.oauth2.client.registration.google.client-secret=dummy",
        "app.cors.allowed-origins=http://localhost:3000"
})
class AdminMonitoringControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @MockitoBean
    private MonitoringSummaryService monitoringSummaryService;
    @MockitoBean
    private AdminFailureInvestigationService failureInvestigationService;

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
    @DisplayName("모니터링 요약 API는 관리자에게 degraded 상태 응답을 반환해야 한다")
    void getSummary_shouldReturnSummaryForAdmin() throws Exception {
        given(monitoringSummaryService.getSummary()).willReturn(new MonitoringSummaryResponse(
                OffsetDateTime.parse("2026-05-16T16:30:00+09:00"),
                MonitoringStatus.DEGRADED,
                new PrometheusStatusResponse(MonitoringStatus.HEALTHY, "Prometheus query API reachable"),
                new ApiMonitoringStatusResponse(MonitoringStatus.DEGRADED, "Some API monitoring metrics are unavailable",
                        128.4, null, 342.0),
                new GpuMonitoringStatusResponse(MonitoringStatus.HEALTHY, "GPU monitoring metrics look healthy",
                        true, true, 42.0, 66.0, 71.0),
                new WorkerMonitoringStatusResponse(MonitoringStatus.UNKNOWN, "Worker monitoring metrics are unavailable",
                        null, null),
                new TemporalMonitoringStatusResponse(MonitoringStatus.UNKNOWN,
                        "Temporal monitoring metrics are unavailable", null)
        ));

        mockMvc.perform(get("/api/v1/admin/monitoring/summary")
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                authentication(List.of("ROLE_ADMIN"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.overallStatus").value("DEGRADED"))
                .andExpect(jsonPath("$.prometheus.status").value("HEALTHY"))
                .andExpect(jsonPath("$.api.status").value("DEGRADED"))
                .andExpect(jsonPath("$.api.requestRatePerMinute").value(128.4))
                .andExpect(jsonPath("$.gpu.status").value("HEALTHY"))
                .andExpect(jsonPath("$.gpu.memoryUsedPercent").value(66.0));
    }

    @Test
    @DisplayName("모니터링 요약 API는 일반 사용자에게 403을 반환해야 한다")
    void getSummary_shouldRejectNonAdmin() throws Exception {
        mockMvc.perform(get("/api/v1/admin/monitoring/summary")
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                authentication(List.of("ROLE_USER"))))))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("모니터링 요약 API는 익명 사용자에게 401을 반환해야 한다")
    void getSummary_shouldRejectAnonymousUser() throws Exception {
        mockMvc.perform(get("/api/v1/admin/monitoring/summary"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    @DisplayName("실패 조사 API는 관리자에게 유저 프로젝트와 Grafana 링크를 반환해야 한다")
    void investigateByEmail_shouldReturnProjectLinksForAdmin() throws Exception {
        UUID userId = UUID.randomUUID();
        UUID projectId = UUID.randomUUID();
        given(failureInvestigationService.investigateByEmail("admin@bukae.test"))
                .willReturn(new AdminFailureInvestigationResponse(
                        new AdminFailureInvestigationResponse.UserSummary(
                                userId,
                                "admin@bukae.test",
                                "Admin",
                                "ACTIVE"
                        ),
                        List.of(new AdminFailureInvestigationResponse.ProjectSummary(
                                projectId,
                                "FAILED",
                                "BENCHMARK_ANALYSIS",
                                "CHALLENGE_MEME",
                                "새 프로젝트",
                                "https://www.youtube.com/@channel",
                                "project-" + projectId,
                                "run-1",
                                "timeout",
                                "요청 처리 시간이 초과되었습니다.",
                                null,
                                null,
                                Map.of("byProject", "https://monitoring.example/d/project")
                        ))
                ));

        mockMvc.perform(get("/api/v1/admin/monitoring/investigations")
                        .param("email", "admin@bukae.test")
                        .with(Objects.requireNonNull(SecurityMockMvcRequestPostProcessors.authentication(
                                authentication(List.of("ROLE_ADMIN"))))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.user.email").value("admin@bukae.test"))
                .andExpect(jsonPath("$.projects[0].projectId").value(projectId.toString()))
                .andExpect(jsonPath("$.projects[0].grafanaLinks.byProject").value("https://monitoring.example/d/project"));
    }

    private UsernamePasswordAuthenticationToken authentication(List<String> authorities) {
        UserPrincipal principal = UserPrincipal.createFromToken(
                UUID.randomUUID(),
                "admin@bukae.test",
                authorities.stream().map(SimpleGrantedAuthority::new).toList());
        return new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities());
    }
}
