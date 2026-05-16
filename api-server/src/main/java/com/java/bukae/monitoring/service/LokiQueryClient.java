package com.java.bukae.monitoring.service;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class LokiQueryClient {

    private final RestTemplate restTemplate;
    private final String baseUrl;

    public LokiQueryClient(
            @Qualifier("lokiRestTemplate") RestTemplate restTemplate,
            @Value("${app.monitoring.loki.base-url:}") String baseUrl
    ) {
        this.restTemplate = restTemplate;
        this.baseUrl = normalizeBaseUrl(baseUrl);
    }

    public boolean isConfigured() {
        return StringUtils.hasText(baseUrl);
    }

    public LokiMetricSample queryScalar(String logQlMetricQuery) {
        if (!isConfigured()) {
            return LokiMetricSample.unavailable("Loki base URL is not configured");
        }

        try {
            URI uri = URI.create(baseUrl
                    + "/loki/api/v1/query?query="
                    + URLEncoder.encode(logQlMetricQuery, StandardCharsets.UTF_8));

            LokiQueryResponse response = restTemplate.getForObject(uri, LokiQueryResponse.class);
            if (response == null) {
                return LokiMetricSample.unavailable("Loki returned an empty response");
            }
            if (!"success".equalsIgnoreCase(response.status())) {
                String message = StringUtils.hasText(response.error())
                        ? response.error()
                        : "Loki returned a non-success status";
                return LokiMetricSample.unavailable(message);
            }
            if (response.data() == null || response.data().result() == null || response.data().result().isEmpty()) {
                return LokiMetricSample.available(0.0d);
            }

            List<Object> value = response.data().result().get(0).value();
            if (value == null || value.size() < 2 || value.get(1) == null) {
                return LokiMetricSample.unavailable("Loki sample value is missing");
            }

            double parsedValue = parseSampleValue(value.get(1));
            return Double.isFinite(parsedValue)
                    ? LokiMetricSample.available(parsedValue)
                    : LokiMetricSample.unavailable("Loki sample value is not finite");
        } catch (RestClientException | IllegalArgumentException exception) {
            log.warn("Loki query failed: {}", exception.getMessage());
            return LokiMetricSample.unavailable("Loki query failed: " + exception.getClass().getSimpleName());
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

    private record LokiQueryResponse(
            String status,
            LokiQueryData data,
            String errorType,
            String error
    ) {
    }

    private record LokiQueryData(
            String resultType,
            List<LokiVectorResult> result
    ) {
    }

    private record LokiVectorResult(
            Map<String, String> metric,
            List<Object> value
    ) {
    }
}
