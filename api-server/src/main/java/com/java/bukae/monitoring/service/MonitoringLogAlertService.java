package com.java.bukae.monitoring.service;

import com.java.bukae.common.notification.SlackWebhookService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Slf4j
@Service
public class MonitoringLogAlertService {

    private final LokiQueryClient lokiQueryClient;
    private final SlackWebhookService slackWebhookService;
    private final MonitoringGrafanaLinkBuilder grafanaLinkBuilder;
    private final boolean enabled;
    private final Duration cooldown;
    private final Map<String, Instant> lastAlertSentAt = new ConcurrentHashMap<>();

    public MonitoringLogAlertService(
            LokiQueryClient lokiQueryClient,
            SlackWebhookService slackWebhookService,
            MonitoringGrafanaLinkBuilder grafanaLinkBuilder,
            @Value("${app.monitoring.log-alert.enabled:false}") boolean enabled,
            @Value("${app.monitoring.log-alert.cooldown-minutes:30}") long cooldownMinutes
    ) {
        this.lokiQueryClient = lokiQueryClient;
        this.slackWebhookService = slackWebhookService;
        this.grafanaLinkBuilder = grafanaLinkBuilder;
        this.enabled = enabled;
        this.cooldown = Duration.ofMinutes(Math.max(cooldownMinutes, 1L));
    }

    @Scheduled(fixedDelayString = "${app.monitoring.log-alert.interval-ms:300000}")
    public void evaluateScheduledAlerts() {
        if (!enabled) {
            return;
        }
        if (!lokiQueryClient.isConfigured()) {
            log.debug("로그 알림 평가를 건너뜁니다. Loki base URL이 설정되지 않았습니다.");
            return;
        }

        alertRules().forEach(this::evaluateRule);
    }

    private void evaluateRule(LogAlertRule rule) {
        LokiMetricSample sample = lokiQueryClient.queryScalar(rule.query());
        if (!sample.available()) {
            log.warn("로그 알림 평가 실패: rule={} reason={}", rule.key(), sample.message());
            return;
        }
        if (sample.value() < rule.threshold()) {
            return;
        }
        if (isCoolingDown(rule.key())) {
            log.info("로그 알림 cooldown 적용: rule={} observed={}", rule.key(), sample.value());
            return;
        }

        Map<String, String> context = new LinkedHashMap<>();
        context.put("rule", rule.key());
        context.put("observed", format(sample.value()));
        context.put("threshold", format(rule.threshold()));
        context.put("window", rule.window());
        context.put("query", rule.query());
        context.put("grafana", grafanaLinkBuilder.uriForPreset(rule.grafanaPreset())
                .map(URI::toString)
                .orElseGet(() -> grafanaLinkBuilder.logsDashboardUri().toString()));

        String message = "Loki 로그 기준치 초과가 감지되었습니다.";
        if (rule.critical()) {
            slackWebhookService.sendCriticalAlert(rule.title(), message, context);
        } else {
            slackWebhookService.sendWarningAlert(rule.title(), message, context);
        }
        lastAlertSentAt.put(rule.key(), Instant.now());
    }

    private boolean isCoolingDown(String ruleKey) {
        Instant previousSentAt = lastAlertSentAt.get(ruleKey);
        return previousSentAt != null && previousSentAt.plus(cooldown).isAfter(Instant.now());
    }

    private List<LogAlertRule> alertRules() {
        return List.of(
                new LogAlertRule(
                        "api-error-burst",
                        "API ERROR 로그 급증",
                        "sum(count_over_time(({service=\"api-server\"} |= \"ERROR\")[5m]))",
                        3.0d,
                        "5m",
                        true,
                        "api-errors"),
                new LogAlertRule(
                        "worker-failure-burst",
                        "AI Worker 실패 로그 감지",
                        "sum(count_over_time(({service=\"bukae-ai-worker\"} |= \"실패\")[10m]))",
                        2.0d,
                        "10m",
                        true,
                        "worker-failures"),
                new LogAlertRule(
                        "planning-pt1-failure",
                        "PT1 planning 실패 로그 감지",
                        "sum(count_over_time(({service=\"bukae-ai-worker\"} |= \"planning_pt1_failed\")[10m]))",
                        1.0d,
                        "10m",
                        false,
                        "pt1"),
                new LogAlertRule(
                        "gemini-slow-call",
                        "느린 Gemini 호출 감지",
                        "sum(count_over_time(({service=\"bukae-ai-worker\"} |= \"느린 Gemini 호출\")[10m]))",
                        1.0d,
                        "10m",
                        false,
                        "gemini"),
                new LogAlertRule(
                        "temporal-error",
                        "Temporal 서버 오류 로그 감지",
                        "sum(count_over_time(({service=\"temporal-server\"} |~ \"(?i)(error|failed|failure|panic|fatal|exception)\" != \"Project workflow\" != \"Completing activity as failed\" != \"Activity task failed\")[10m]))",
                        3.0d,
                        "10m",
                        true,
                        "temporal")
        );
    }

    private String format(double value) {
        if (value == Math.rint(value)) {
            return String.valueOf((long) value);
        }
        return String.valueOf(value);
    }

    private record LogAlertRule(
            String key,
            String title,
            String query,
            double threshold,
            String window,
            boolean critical,
            String grafanaPreset
    ) {
    }
}
