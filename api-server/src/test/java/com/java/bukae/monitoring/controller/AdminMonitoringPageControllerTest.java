package com.java.bukae.monitoring.controller;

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
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;

import java.net.URI;
import java.time.OffsetDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;

class AdminMonitoringPageControllerTest {

    @Test
    @DisplayName("관리자 refresh session이면 HTML 리소스를 반환한다")
    void getMonitoringPage_shouldReturnPageForAdminRefreshSession() {
        AdminMonitoringPageAccessService accessService = mock(AdminMonitoringPageAccessService.class);
        MonitoringSummaryService monitoringSummaryService = mock(MonitoringSummaryService.class);
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());
        AdminMonitoringPageController controller = new AdminMonitoringPageController(
                accessService,
                monitoringSummaryService,
                grafanaLinkBuilder);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "refresh-token"));

        ResponseEntity<?> response = controller.getMonitoringPage(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isInstanceOf(Resource.class);
    }

    @Test
    @DisplayName("refresh session이 없으면 401을 반환한다")
    void getMonitoringPage_shouldReturn401WhenUnauthenticated() {
        AdminMonitoringPageAccessService accessService = mock(AdminMonitoringPageAccessService.class);
        MonitoringSummaryService monitoringSummaryService = mock(MonitoringSummaryService.class);
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        given(accessService.verifyRefreshSession(""))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.unauthenticated());
        AdminMonitoringPageController controller = new AdminMonitoringPageController(
                accessService,
                monitoringSummaryService,
                grafanaLinkBuilder);

        ResponseEntity<?> response = controller.getMonitoringPage(new MockHttpServletRequest());

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.UNAUTHORIZED);
    }

    @Test
    @DisplayName("일반 사용자의 refresh session이면 403을 반환한다")
    void getMonitoringPage_shouldReturn403WhenNonAdmin() {
        AdminMonitoringPageAccessService accessService = mock(AdminMonitoringPageAccessService.class);
        MonitoringSummaryService monitoringSummaryService = mock(MonitoringSummaryService.class);
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.forbidden());
        AdminMonitoringPageController controller = new AdminMonitoringPageController(
                accessService,
                monitoringSummaryService,
                grafanaLinkBuilder);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "refresh-token"));

        ResponseEntity<?> response = controller.getMonitoringPage(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
    }

    @Test
    @DisplayName("관리자 refresh session이면 summary JSON을 반환한다")
    void getMonitoringSummary_shouldReturnSummaryForAdminRefreshSession() {
        AdminMonitoringPageAccessService accessService = mock(AdminMonitoringPageAccessService.class);
        MonitoringSummaryService monitoringSummaryService = mock(MonitoringSummaryService.class);
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        MonitoringSummaryResponse summary = summary();
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());
        given(monitoringSummaryService.getSummary()).willReturn(summary);
        AdminMonitoringPageController controller = new AdminMonitoringPageController(
                accessService,
                monitoringSummaryService,
                grafanaLinkBuilder);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "refresh-token"));

        ResponseEntity<?> response = controller.getMonitoringSummary(request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).isSameAs(summary);
    }

    @Test
    @DisplayName("관리자 refresh session이면 Grafana preset 링크로 리다이렉트한다")
    void redirectToGrafana_shouldReturnRedirectForAdminRefreshSession() {
        AdminMonitoringPageAccessService accessService = mock(AdminMonitoringPageAccessService.class);
        MonitoringSummaryService monitoringSummaryService = mock(MonitoringSummaryService.class);
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        URI grafanaUri = URI.create("http://127.0.0.1:3000/explore");
        given(accessService.verifyRefreshSession("refresh-token"))
                .willReturn(AdminMonitoringPageAccessService.AdminMonitoringPageAccess.allowed());
        given(grafanaLinkBuilder.uriForPreset("api-errors")).willReturn(Optional.of(grafanaUri));
        AdminMonitoringPageController controller = new AdminMonitoringPageController(
                accessService,
                monitoringSummaryService,
                grafanaLinkBuilder);
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("refresh_token", "refresh-token"));

        ResponseEntity<?> response = controller.redirectToGrafana("api-errors", request);

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.FOUND);
        assertThat(response.getHeaders().getLocation()).isEqualTo(grafanaUri);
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
