package com.java.bukae.monitoring.dto.response;

public record GpuMonitoringStatusResponse(
        MonitoringStatus status,
        String message,
        Boolean hostUp,
        Boolean exporterUp,
        Double utilizationPercent,
        Double memoryUsedPercent,
        Double temperatureCelsius
) {
}
