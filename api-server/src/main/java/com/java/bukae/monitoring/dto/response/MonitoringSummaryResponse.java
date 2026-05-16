package com.java.bukae.monitoring.dto.response;

import java.time.OffsetDateTime;

public record MonitoringSummaryResponse(
        OffsetDateTime generatedAt,
        MonitoringStatus overallStatus,
        PrometheusStatusResponse prometheus,
        ApiMonitoringStatusResponse api,
        GpuMonitoringStatusResponse gpu,
        WorkerMonitoringStatusResponse worker,
        TemporalMonitoringStatusResponse temporal
) {
}
