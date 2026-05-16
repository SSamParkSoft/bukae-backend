package com.java.bukae.monitoring.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class PrometheusQueryClient {

    private final RestTemplate restTemplate;
    private final String baseUrl;

    public PrometheusQueryClient(
            @Qualifier("prometheusRestTemplate") RestTemplate restTemplate,
            @Value("${app.monitoring.prometheus.base-url:}") String baseUrl
    ) {
        this.restTemplate = restTemplate;
        this.baseUrl = normalizeBaseUrl(baseUrl);
    }

    public boolean isConfigured() {
        return StringUtils.hasText(baseUrl);
    }

    public PrometheusMetricSample queryDouble(String promQl) {
        if (!isConfigured()) {
            return PrometheusMetricSample.unavailable("Prometheus base URL is not configured");
        }

        try {
            URI uri = UriComponentsBuilder.fromUriString(baseUrl)
                    .path("/api/v1/query")
                    .queryParam("query", promQl)
                    .build()
                    .encode()
                    .toUri();

            PrometheusQueryResponse response = restTemplate.getForObject(uri, PrometheusQueryResponse.class);
            if (response == null) {
                return PrometheusMetricSample.unavailable("Prometheus returned an empty response");
            }
            if (!"success".equalsIgnoreCase(response.status())) {
                String message = StringUtils.hasText(response.error())
                        ? response.error()
                        : "Prometheus returned a non-success status";
                return PrometheusMetricSample.unavailable(message);
            }
            if (response.data() == null || response.data().result() == null || response.data().result().isEmpty()) {
                return PrometheusMetricSample.unavailable("Prometheus returned no sample data");
            }

            List<Object> value = response.data().result().get(0).value();
            if (value == null || value.size() < 2 || value.get(1) == null) {
                return PrometheusMetricSample.unavailable("Prometheus sample value is missing");
            }

            double parsedValue = parseSampleValue(value.get(1));
            return Double.isFinite(parsedValue)
                    ? PrometheusMetricSample.available(parsedValue)
                    : PrometheusMetricSample.unavailable("Prometheus sample value is not finite");
        } catch (RestClientException | IllegalArgumentException exception) {
            log.warn("Prometheus query failed: {}", exception.getMessage());
            return PrometheusMetricSample.unavailable("Prometheus query failed: " + exception.getClass().getSimpleName());
        }
    }

    private String normalizeBaseUrl(String candidate) {
        if (!StringUtils.hasText(candidate)) {
            return "";
        }
        return candidate.endsWith("/") ? candidate.substring(0, candidate.length() - 1) : candidate;
    }

    private double parseSampleValue(Object rawValue) {
        if (rawValue instanceof Number number) {
            return number.doubleValue();
        }
        return Double.parseDouble(rawValue.toString());
    }

    private record PrometheusQueryResponse(
            String status,
            PrometheusQueryData data,
            String errorType,
            String error
    ) {
    }

    private record PrometheusQueryData(
            String resultType,
            List<PrometheusVectorResult> result
    ) {
    }

    private record PrometheusVectorResult(
            Map<String, String> metric,
            List<Object> value
    ) {
    }
}
