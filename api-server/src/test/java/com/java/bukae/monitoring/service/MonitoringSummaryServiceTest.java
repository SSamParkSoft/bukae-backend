package com.java.bukae.monitoring.service;

import com.java.bukae.monitoring.dto.response.MonitoringStatus;
import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class MonitoringSummaryServiceTest {

    @Mock
    private PrometheusQueryClient prometheusQueryClient;

    @Test
    @DisplayName("Prometheus 일부 질의가 실패해도 요약 API는 degraded 응답을 반환해야 한다")
    void getSummary_shouldReturnPartialDegradedStatus() {
        MonitoringSummaryService service = new MonitoringSummaryService(prometheusQueryClient, "api-server");

        when(prometheusQueryClient.isConfigured()).thenReturn(true);
        when(prometheusQueryClient.queryDouble(anyString())).thenAnswer(invocation -> {
            String query = invocation.getArgument(0, String.class);
            if (query.contains("status=~\"5..\"")) {
                return PrometheusMetricSample.unavailable("Prometheus query failed: SocketTimeoutException");
            }
            if (query.contains("http_server_requests_seconds_bucket")) {
                return PrometheusMetricSample.available(342.0d);
            }
            if (query.contains("http_server_requests_seconds_count")) {
                return PrometheusMetricSample.available(128.4d);
            }
            return PrometheusMetricSample.unavailable("Prometheus returned no sample data");
        });

        MonitoringSummaryResponse response = service.getSummary();

        assertThat(response.overallStatus()).isEqualTo(MonitoringStatus.DEGRADED);
        assertThat(response.prometheus().status()).isEqualTo(MonitoringStatus.HEALTHY);
        assertThat(response.api().status()).isEqualTo(MonitoringStatus.DEGRADED);
        assertThat(response.api().requestRatePerMinute()).isEqualTo(128.4d);
        assertThat(response.api().errorRate5xxPercent()).isNull();
        assertThat(response.worker().status()).isEqualTo(MonitoringStatus.UNKNOWN);
        assertThat(response.temporal().status()).isEqualTo(MonitoringStatus.UNKNOWN);
    }
}
