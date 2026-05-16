package com.java.bukae.monitoring.controller;

import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.service.AdminMonitoringPageAccessService;
import com.java.bukae.monitoring.service.MonitoringGrafanaLinkBuilder;
import com.java.bukae.monitoring.service.MonitoringSummaryService;
import com.java.bukae.security.util.CookieUtils;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.Resource;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import java.net.URI;
import java.util.Optional;

@Slf4j
@RestController
@RequiredArgsConstructor
public class AdminMonitoringPageController {

    private static final Resource MONITORING_PAGE = new ClassPathResource("admin/monitoring.html");

    private final AdminMonitoringPageAccessService accessService;
    private final MonitoringSummaryService monitoringSummaryService;
    private final MonitoringGrafanaLinkBuilder grafanaLinkBuilder;

    @GetMapping(value = "/admin/monitoring", produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<?> getMonitoringPage(HttpServletRequest request) {
        String refreshToken = CookieUtils.getCookie(request, "refresh_token")
                .map(Cookie::getValue)
                .orElse("");
        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access =
                accessService.verifyRefreshSession(refreshToken);

        if (!access.authenticated()) {
            return simpleHtml(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        if (!access.admin()) {
            return simpleHtml(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }

        log.info("관리자 모니터링 페이지 접근 허용");
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore())
                .body(MONITORING_PAGE);
    }

    @GetMapping(value = "/admin/monitoring/summary", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<?> getMonitoringSummary(HttpServletRequest request) {
        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access = verifyAccess(request);
        if (!access.authenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).build();
        }
        if (!access.admin()) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN).build();
        }
        MonitoringSummaryResponse response = monitoringSummaryService.getSummary();
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @GetMapping("/admin/monitoring/grafana/{preset}")
    public ResponseEntity<?> redirectToGrafana(
            @PathVariable String preset,
            HttpServletRequest request
    ) {
        AdminMonitoringPageAccessService.AdminMonitoringPageAccess access = verifyAccess(request);
        if (!access.authenticated()) {
            return simpleHtml(HttpStatus.UNAUTHORIZED, "로그인이 필요합니다.");
        }
        if (!access.admin()) {
            return simpleHtml(HttpStatus.FORBIDDEN, "관리자 권한이 필요합니다.");
        }

        Optional<URI> redirectUri = grafanaLinkBuilder.uriForPreset(preset);
        if (redirectUri.isEmpty()) {
            return simpleHtml(HttpStatus.NOT_FOUND, "지원하지 않는 Grafana 링크입니다.");
        }
        return ResponseEntity.status(HttpStatus.FOUND)
                .location(redirectUri.get())
                .cacheControl(CacheControl.noStore())
                .build();
    }

    private AdminMonitoringPageAccessService.AdminMonitoringPageAccess verifyAccess(HttpServletRequest request) {
        String refreshToken = CookieUtils.getCookie(request, "refresh_token")
                .map(Cookie::getValue)
                .orElse("");
        return accessService.verifyRefreshSession(refreshToken);
    }

    private ResponseEntity<String> simpleHtml(HttpStatus status, String message) {
        return ResponseEntity.status(status)
                .contentType(MediaType.TEXT_HTML)
                .cacheControl(CacheControl.noStore())
                .body("""
                        <!doctype html>
                        <html lang="ko">
                        <head>
                          <meta charset="utf-8">
                          <meta name="viewport" content="width=device-width, initial-scale=1">
                          <title>Access Required</title>
                        </head>
                        <body style="font-family: system-ui, sans-serif; padding: 32px;">
                          <h1>Access Required</h1>
                          <p>%s</p>
                        </body>
                        </html>
                        """.formatted(message));
    }
}
