package com.java.bukae.monitoring.service;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class MonitoringGrafanaLinkBuilderTest {

    @Test
    @DisplayName("logs preset은 로그 대시보드 URL을 반환한다")
    void uriForPreset_shouldReturnLogsDashboardUri() {
        MonitoringGrafanaLinkBuilder builder = new MonitoringGrafanaLinkBuilder("http://grafana.local/");

        URI uri = builder.uriForPreset("logs").orElseThrow();

        assertThat(uri.toString())
                .startsWith("http://grafana.local/d/bukae-logs-overview/bukae-logs-overview")
                .contains("from=now-6h")
                .contains("to=now");
    }

    @Test
    @DisplayName("Explore preset은 Loki datasource와 LogQL을 포함한 deep link를 반환한다")
    void uriForPreset_shouldReturnExploreUri() {
        MonitoringGrafanaLinkBuilder builder = new MonitoringGrafanaLinkBuilder("http://grafana.local");

        URI uri = builder.uriForPreset("api-errors").orElseThrow();

        assertThat(uri.toString())
                .startsWith("http://grafana.local/explore")
                .contains("panes=")
                .contains("schemaVersion=1")
                .contains("api-server");
    }

    @Test
    @DisplayName("지원하지 않는 preset은 empty를 반환한다")
    void uriForPreset_shouldReturnEmptyForUnknownPreset() {
        MonitoringGrafanaLinkBuilder builder = new MonitoringGrafanaLinkBuilder("http://grafana.local");

        assertThat(builder.uriForPreset("unknown")).isEmpty();
    }
}
