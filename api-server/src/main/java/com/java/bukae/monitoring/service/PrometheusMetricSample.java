package com.java.bukae.monitoring.service;

public record PrometheusMetricSample(
        Double value,
        String issue
) {
    public static PrometheusMetricSample available(double value) {
        return new PrometheusMetricSample(value, null);
    }

    public static PrometheusMetricSample unavailable(String issue) {
        return new PrometheusMetricSample(null, issue);
    }

    public boolean isAvailable() {
        return value != null;
    }
}
