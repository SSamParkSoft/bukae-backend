package com.java.bukae.monitoring.dto.response;

public record ApiMonitoringStatusResponse(
        MonitoringStatus status,
        String message,
        Double requestRatePerMinute,
        Double errorRate5xxPercent,
        Double latencyP95Ms
) {
}
