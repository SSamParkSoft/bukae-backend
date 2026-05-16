package com.java.bukae.monitoring.dto.response;

public record TemporalMonitoringStatusResponse(
        MonitoringStatus status,
        String message,
        Boolean clientUp
) {
}
