package com.java.bukae.monitoring.service;

public record LokiMetricSample(
        boolean available,
        Double value,
        String message
) {

    public static LokiMetricSample available(double value) {
        return new LokiMetricSample(true, value, null);
    }

    public static LokiMetricSample unavailable(String message) {
        return new LokiMetricSample(false, null, message);
    }
}
