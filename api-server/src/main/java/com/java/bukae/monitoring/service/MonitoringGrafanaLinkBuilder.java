package com.java.bukae.monitoring.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Optional;

@Service
public class MonitoringGrafanaLinkBuilder {

    private static final String DASHBOARD_PATH = "/d/bukae-logs-overview/bukae-logs-overview";
    private static final Map<String, String> EXPLORE_PRESETS = Map.of(
            "api-errors", "{service=\"api-server\"} |= \"ERROR\"",
            "api-warnings", "{service=\"api-server\"} |= \"WARN\"",
            "worker-failures", "{service=\"bukae-ai-worker\"} |= \"실패\"",
            "gemini", "{service=\"bukae-ai-worker\"} |= \"GeminiClient\"",
            "pt1", "{service=\"bukae-ai-worker\"} |= \"planning_pt1_failed\"",
            "temporal", "{service=\"temporal-server\"}"
    );

    private final String baseUrl;

    public MonitoringGrafanaLinkBuilder(
            @Value("${app.monitoring.grafana.base-url:http://127.0.0.1:3000}") String baseUrl
    ) {
        this.baseUrl = normalizeBaseUrl(baseUrl);
    }

    public URI logsDashboardUri() {
        return URI.create(baseUrl + DASHBOARD_PATH + "?orgId=1&from=now-6h&to=now");
    }

    public Optional<URI> uriForPreset(String preset) {
        if ("logs".equals(preset)) {
            return Optional.of(logsDashboardUri());
        }

        String query = EXPLORE_PRESETS.get(preset);
        if (!StringUtils.hasText(query)) {
            return Optional.empty();
        }
        return Optional.of(exploreUri(query));
    }

    public URI exploreUri(String logQlQuery) {
        String panes = """
                {"A":{"datasource":"Loki","queries":[{"refId":"A","datasource":{"type":"loki","uid":"Loki"},"expr":"%s","queryType":"range"}],"range":{"from":"now-6h","to":"now"}}}
                """.formatted(escapeJson(logQlQuery)).strip();
        return URI.create(baseUrl
                + "/explore?panes="
                + URLEncoder.encode(panes, StandardCharsets.UTF_8)
                + "&schemaVersion=1&orgId=1");
    }

    private String normalizeBaseUrl(String candidate) {
        if (!StringUtils.hasText(candidate)) {
            return "http://127.0.0.1:3000";
        }
        return candidate.endsWith("/") ? candidate.substring(0, candidate.length() - 1) : candidate;
    }

    private String escapeJson(String value) {
        return value
                .replace("\\", "\\\\")
                .replace("\"", "\\\"");
    }
}
