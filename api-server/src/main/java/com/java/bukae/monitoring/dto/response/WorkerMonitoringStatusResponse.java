package com.java.bukae.monitoring.dto.response;

public record WorkerMonitoringStatusResponse(
        MonitoringStatus status,
        String message,
        Boolean workerUp,
        Double heartbeatAgeSeconds
) {
}
