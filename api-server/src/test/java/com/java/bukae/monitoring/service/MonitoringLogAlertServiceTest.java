package com.java.bukae.monitoring.service;

import com.java.bukae.common.notification.SlackWebhookService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.util.Optional;

import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MonitoringLogAlertServiceTest {

    @Test
    @DisplayName("비활성화 상태에서는 Loki를 조회하지 않는다")
    void evaluateScheduledAlerts_shouldSkipWhenDisabled() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, mock(SlackWebhookService.class), false);

        service.evaluateScheduledAlerts();

        verify(lokiQueryClient, never()).isConfigured();
    }

    @Test
    @DisplayName("API ERROR 로그가 기준치를 넘으면 Slack critical alert를 전송한다")
    void evaluateScheduledAlerts_shouldSendCriticalAlertWhenApiErrorsExceedThreshold() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        SlackWebhookService slackWebhookService = mock(SlackWebhookService.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, slackWebhookService, true);
        when(lokiQueryClient.isConfigured()).thenReturn(true);
        when(lokiQueryClient.queryScalar(contains("api-server")))
                .thenReturn(LokiMetricSample.available(3.0d));
        when(lokiQueryClient.queryScalar(contains("bukae-ai-worker")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("temporal-server")))
                .thenReturn(LokiMetricSample.available(0.0d));

        service.evaluateScheduledAlerts();

        verify(slackWebhookService).sendCriticalAlert(
                eq("API ERROR 로그 급증"),
                eq("Loki 로그 기준치 초과가 감지되었습니다."),
                anyMap());
    }

    @Test
    @DisplayName("기준치 미만이면 Slack alert를 전송하지 않는다")
    void evaluateScheduledAlerts_shouldNotSendAlertBelowThreshold() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        SlackWebhookService slackWebhookService = mock(SlackWebhookService.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, slackWebhookService, true);
        when(lokiQueryClient.isConfigured()).thenReturn(true);
        when(lokiQueryClient.queryScalar(contains("api-server")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("bukae-ai-worker")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("temporal-server")))
                .thenReturn(LokiMetricSample.available(0.0d));

        service.evaluateScheduledAlerts();

        verify(slackWebhookService, never()).sendCriticalAlert(contains("로그"), contains("Loki"), anyMap());
        verify(slackWebhookService, never()).sendWarningAlert(contains("로그"), contains("Loki"), anyMap());
    }

    @Test
    @DisplayName("warning 규칙이 기준치를 넘으면 Slack warning alert를 전송한다")
    void evaluateScheduledAlerts_shouldSendWarningAlertForPlanningPt1Failure() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        SlackWebhookService slackWebhookService = mock(SlackWebhookService.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, slackWebhookService, true);
        when(lokiQueryClient.isConfigured()).thenReturn(true);
        when(lokiQueryClient.queryScalar(contains("api-server")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("\"실패\"")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("planning_pt1_failed")))
                .thenReturn(LokiMetricSample.available(1.0d));
        when(lokiQueryClient.queryScalar(contains("느린 Gemini 호출")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("temporal-server")))
                .thenReturn(LokiMetricSample.available(0.0d));

        service.evaluateScheduledAlerts();

        verify(slackWebhookService).sendWarningAlert(
                eq("PT1 planning 실패 로그 감지"),
                eq("Loki 로그 기준치 초과가 감지되었습니다."),
                anyMap());
    }

    @Test
    @DisplayName("동일 규칙은 cooldown 동안 Slack alert를 중복 전송하지 않는다")
    void evaluateScheduledAlerts_shouldSuppressDuplicateAlertDuringCooldown() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        SlackWebhookService slackWebhookService = mock(SlackWebhookService.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, slackWebhookService, true);
        when(lokiQueryClient.isConfigured()).thenReturn(true);
        when(lokiQueryClient.queryScalar(contains("api-server")))
                .thenReturn(LokiMetricSample.available(3.0d));
        when(lokiQueryClient.queryScalar(contains("bukae-ai-worker")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("temporal-server")))
                .thenReturn(LokiMetricSample.available(0.0d));

        service.evaluateScheduledAlerts();
        service.evaluateScheduledAlerts();

        verify(slackWebhookService).sendCriticalAlert(
                eq("API ERROR 로그 급증"),
                eq("Loki 로그 기준치 초과가 감지되었습니다."),
                anyMap());
    }

    @Test
    @DisplayName("Temporal 앱 workflow 실패 문구는 서버 오류 알림에서 제외하고 완화된 기준치를 적용한다")
    void evaluateScheduledAlerts_shouldFilterApplicationWorkflowFailuresFromTemporalServerAlert() {
        LokiQueryClient lokiQueryClient = mock(LokiQueryClient.class);
        SlackWebhookService slackWebhookService = mock(SlackWebhookService.class);
        MonitoringLogAlertService service = newService(lokiQueryClient, slackWebhookService, true);
        when(lokiQueryClient.isConfigured()).thenReturn(true);
        when(lokiQueryClient.queryScalar(contains("api-server")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(contains("bukae-ai-worker")))
                .thenReturn(LokiMetricSample.available(0.0d));
        when(lokiQueryClient.queryScalar(argThat(query ->
                query != null
                        && query.contains("temporal-server")
                        && query.contains("Project workflow")
                        && query.contains("Completing activity as failed")
                        && query.contains("Activity task failed"))))
                .thenReturn(LokiMetricSample.available(2.0d));

        service.evaluateScheduledAlerts();

        verify(lokiQueryClient).queryScalar(argThat(query ->
                query != null
                        && query.contains("temporal-server")
                        && query.contains("Project workflow")
                        && query.contains("Completing activity as failed")
                        && query.contains("Activity task failed")));
        verify(slackWebhookService, never()).sendCriticalAlert(
                eq("Temporal 서버 오류 로그 감지"),
                eq("Loki 로그 기준치 초과가 감지되었습니다."),
                anyMap());
    }

    private MonitoringLogAlertService newService(
            LokiQueryClient lokiQueryClient,
            SlackWebhookService slackWebhookService,
            boolean enabled
    ) {
        MonitoringGrafanaLinkBuilder grafanaLinkBuilder = mock(MonitoringGrafanaLinkBuilder.class);
        when(grafanaLinkBuilder.uriForPreset(org.mockito.ArgumentMatchers.anyString()))
                .thenReturn(Optional.of(URI.create("http://127.0.0.1:3000/explore")));
        when(grafanaLinkBuilder.logsDashboardUri())
                .thenReturn(URI.create("http://127.0.0.1:3000/d/bukae-logs-overview"));
        return new MonitoringLogAlertService(
                lokiQueryClient,
                slackWebhookService,
                grafanaLinkBuilder,
                enabled,
                30L);
    }
}
