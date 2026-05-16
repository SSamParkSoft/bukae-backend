package com.java.bukae.monitoring.dto.response;

public record PrometheusStatusResponse(
        MonitoringStatus status,
        String message
) {
}
