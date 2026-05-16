package com.java.bukae.monitoring.service;

import com.java.bukae.monitoring.dto.response.ApiMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.GpuMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.MonitoringStatus;
import com.java.bukae.monitoring.dto.response.MonitoringSummaryResponse;
import com.java.bukae.monitoring.dto.response.PrometheusStatusResponse;
import com.java.bukae.monitoring.dto.response.TemporalMonitoringStatusResponse;
import com.java.bukae.monitoring.dto.response.WorkerMonitoringStatusResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

@Service
public class MonitoringSummaryService {

    private static final ZoneId API_ZONE = ZoneId.of("Asia/Seoul");
    private static final double API_ERROR_RATE_CRITICAL_PERCENT = 5.0d;
    private static final double API_LATENCY_WARNING_MS = 1500.0d;
    private static final double API_LATENCY_CRITICAL_MS = 3000.0d;
    private static final double WORKER_UP_THRESHOLD = 0.5d;
    private static final double HEARTBEAT_STALE_SECONDS = 120.0d;
    private static final double GPU_MEMORY_WARNING_PERCENT = 90.0d;
    private static final double GPU_TEMPERATURE_WARNING_CELSIUS = 80.0d;

    private final PrometheusQueryClient prometheusQueryClient;
    private final String applicationName;

    public MonitoringSummaryService(
            PrometheusQueryClient prometheusQueryClient,
            @Value("${spring.application.name}") String applicationName
    ) {
        this.prometheusQueryClient = prometheusQueryClient;
        this.applicationName = applicationName;
    }

    public MonitoringSummaryResponse getSummary() {
        if (!prometheusQueryClient.isConfigured()) {
            String message = "Prometheus base URL is not configured";
            return new MonitoringSummaryResponse(
                    OffsetDateTime.now(API_ZONE),
                    MonitoringStatus.DEGRADED,
                    new PrometheusStatusResponse(MonitoringStatus.UNKNOWN, message),
                    new ApiMonitoringStatusResponse(MonitoringStatus.UNKNOWN, message, null, null, null),
                    new GpuMonitoringStatusResponse(MonitoringStatus.UNKNOWN, message, null, null, null, null, null),
                    new WorkerMonitoringStatusResponse(MonitoringStatus.UNKNOWN, message, null, null),
                    new TemporalMonitoringStatusResponse(MonitoringStatus.UNKNOWN, message, null)
            );
        }

        PrometheusMetricSample requestRate = prometheusQueryClient.queryDouble(requestRateQuery());
        PrometheusMetricSample errorRate = prometheusQueryClient.queryDouble(errorRateQuery());
        PrometheusMetricSample latencyP95 = prometheusQueryClient.queryDouble(latencyP95Query());
        PrometheusMetricSample gpuHostUp = prometheusQueryClient.queryDouble("max(up{job=\"gpu-node\"})");
        PrometheusMetricSample gpuExporterUp = prometheusQueryClient.queryDouble("max(up{job=\"gpu-dcgm\"})");
        PrometheusMetricSample gpuUtilization = prometheusQueryClient.queryDouble("avg(DCGM_FI_DEV_GPU_UTIL)");
        PrometheusMetricSample gpuMemoryUsedPercent = prometheusQueryClient.queryDouble(
                "max((DCGM_FI_DEV_FB_USED / clamp_min(DCGM_FI_DEV_FB_USED + DCGM_FI_DEV_FB_FREE, 1)) * 100)");
        PrometheusMetricSample gpuTemperature = prometheusQueryClient.queryDouble("max(DCGM_FI_DEV_GPU_TEMP)");
        PrometheusMetricSample workerUp = prometheusQueryClient.queryDouble("max(bukae_worker_up)");
        PrometheusMetricSample workerHeartbeatAge = prometheusQueryClient
                .queryDouble("time() - max(bukae_worker_last_heartbeat_timestamp_seconds)");
        PrometheusMetricSample temporalClientUp = prometheusQueryClient.queryDouble("max(bukae_temporal_client_up)");

        PrometheusStatusResponse prometheus = buildPrometheusStatus(List.of(
                requestRate,
                errorRate,
                latencyP95,
                gpuHostUp,
                gpuExporterUp,
                gpuUtilization,
                gpuMemoryUsedPercent,
                gpuTemperature,
                workerUp,
                workerHeartbeatAge,
                temporalClientUp));
        ApiMonitoringStatusResponse api = buildApiStatus(requestRate, errorRate, latencyP95);
        GpuMonitoringStatusResponse gpu = buildGpuStatus(
                gpuHostUp,
                gpuExporterUp,
                gpuUtilization,
                gpuMemoryUsedPercent,
                gpuTemperature);
        WorkerMonitoringStatusResponse worker = buildWorkerStatus(workerUp, workerHeartbeatAge);
        TemporalMonitoringStatusResponse temporal = buildTemporalStatus(temporalClientUp);

        return new MonitoringSummaryResponse(
                OffsetDateTime.now(API_ZONE),
                combine(prometheus.status(), api.status(), gpu.status(), worker.status(), temporal.status()),
                prometheus,
                api,
                gpu,
                worker,
                temporal
        );
    }

    private PrometheusStatusResponse buildPrometheusStatus(List<PrometheusMetricSample> samples) {
        return samples.stream().anyMatch(PrometheusMetricSample::isAvailable)
                ? new PrometheusStatusResponse(MonitoringStatus.HEALTHY, "Prometheus query API reachable")
                : new PrometheusStatusResponse(
                        MonitoringStatus.DOWN,
                        firstIssue(samples, "Prometheus returned no monitoring samples"));
    }

    private ApiMonitoringStatusResponse buildApiStatus(
            PrometheusMetricSample requestRate,
            PrometheusMetricSample errorRate,
            PrometheusMetricSample latencyP95
    ) {
        List<String> issues = collectIssues(
                "requestRatePerMinute", requestRate,
                "errorRate5xxPercent", errorRate,
                "latencyP95Ms", latencyP95);

        boolean hasAnyMetric = requestRate.isAvailable() || errorRate.isAvailable() || latencyP95.isAvailable();
        Double requestRateValue = round(requestRate.value());
        Double errorRateValue = round(errorRate.value());
        Double latencyValue = round(latencyP95.value());

        if (!hasAnyMetric) {
            return new ApiMonitoringStatusResponse(
                    MonitoringStatus.UNKNOWN,
                    summarizeIssues(issues, "API monitoring metrics are unavailable"),
                    null,
                    null,
                    null);
        }

        MonitoringStatus status = MonitoringStatus.HEALTHY;
        String message = "API monitoring metrics look healthy";

        if ((errorRateValue != null && errorRateValue >= API_ERROR_RATE_CRITICAL_PERCENT)
                || (latencyValue != null && latencyValue >= API_LATENCY_CRITICAL_MS)) {
            status = MonitoringStatus.DOWN;
            message = "API error rate or latency crossed the critical threshold";
        } else if (!issues.isEmpty()
                || (errorRateValue != null && errorRateValue > 0.0d)
                || (latencyValue != null && latencyValue >= API_LATENCY_WARNING_MS)) {
            status = MonitoringStatus.DEGRADED;
            message = !issues.isEmpty()
                    ? summarizeIssues(issues, "Some API monitoring metrics are unavailable")
                    : "API error rate or latency crossed the warning threshold";
        }

        return new ApiMonitoringStatusResponse(status, message, requestRateValue, errorRateValue, latencyValue);
    }

    private GpuMonitoringStatusResponse buildGpuStatus(
            PrometheusMetricSample hostUp,
            PrometheusMetricSample exporterUp,
            PrometheusMetricSample utilization,
            PrometheusMetricSample memoryUsedPercent,
            PrometheusMetricSample temperature
    ) {
        List<String> issues = collectIssues(
                "gpuHostUp", hostUp,
                "gpuExporterUp", exporterUp,
                "gpuUtilizationPercent", utilization,
                "gpuMemoryUsedPercent", memoryUsedPercent,
                "gpuTemperatureCelsius", temperature);
        boolean hasAnyMetric = hostUp.isAvailable()
                || exporterUp.isAvailable()
                || utilization.isAvailable()
                || memoryUsedPercent.isAvailable()
                || temperature.isAvailable();

        if (!hasAnyMetric) {
            return new GpuMonitoringStatusResponse(
                    MonitoringStatus.UNKNOWN,
                    summarizeIssues(issues, "GPU monitoring metrics are unavailable"),
                    null,
                    null,
                    null,
                    null,
                    null);
        }

        Boolean hostUpValue = hostUp.value() == null ? null : hostUp.value() >= WORKER_UP_THRESHOLD;
        Boolean exporterUpValue = exporterUp.value() == null ? null : exporterUp.value() >= WORKER_UP_THRESHOLD;
        Double utilizationValue = round(utilization.value());
        Double memoryUsedValue = round(memoryUsedPercent.value());
        Double temperatureValue = round(temperature.value());

        if (Boolean.FALSE.equals(hostUpValue) || Boolean.FALSE.equals(exporterUpValue)) {
            return new GpuMonitoringStatusResponse(
                    MonitoringStatus.DOWN,
                    "GPU host or DCGM exporter is down",
                    hostUpValue,
                    exporterUpValue,
                    utilizationValue,
                    memoryUsedValue,
                    temperatureValue);
        }

        MonitoringStatus status = MonitoringStatus.HEALTHY;
        String message = "GPU monitoring metrics look healthy";
        if (!issues.isEmpty()
                || (memoryUsedValue != null && memoryUsedValue >= GPU_MEMORY_WARNING_PERCENT)
                || (temperatureValue != null && temperatureValue >= GPU_TEMPERATURE_WARNING_CELSIUS)) {
            status = MonitoringStatus.DEGRADED;
            message = issues.isEmpty()
                    ? "GPU memory or temperature crossed the warning threshold"
                    : summarizeIssues(issues, "Some GPU monitoring metrics are unavailable");
        }

        return new GpuMonitoringStatusResponse(
                status,
                message,
                hostUpValue,
                exporterUpValue,
                utilizationValue,
                memoryUsedValue,
                temperatureValue);
    }

    private WorkerMonitoringStatusResponse buildWorkerStatus(
            PrometheusMetricSample workerUp,
            PrometheusMetricSample workerHeartbeatAge
    ) {
        List<String> issues = collectIssues(
                "workerUp", workerUp,
                "heartbeatAgeSeconds", workerHeartbeatAge);
        boolean hasAnyMetric = workerUp.isAvailable() || workerHeartbeatAge.isAvailable();

        if (!hasAnyMetric) {
            return new WorkerMonitoringStatusResponse(
                    MonitoringStatus.UNKNOWN,
                    summarizeIssues(issues, "Worker monitoring metrics are unavailable"),
                    null,
                    null);
        }

        Boolean workerUpValue = workerUp.value() == null ? null : workerUp.value() >= WORKER_UP_THRESHOLD;
        Double heartbeatAgeValue = round(workerHeartbeatAge.value());

        if (Boolean.FALSE.equals(workerUpValue)) {
            return new WorkerMonitoringStatusResponse(
                    MonitoringStatus.DOWN,
                    "Worker exporter reports the worker as down",
                    false,
                    heartbeatAgeValue);
        }

        if (heartbeatAgeValue != null && heartbeatAgeValue > HEARTBEAT_STALE_SECONDS) {
            return new WorkerMonitoringStatusResponse(
                    MonitoringStatus.DEGRADED,
                    "Worker heartbeat is stale",
                    workerUpValue,
                    heartbeatAgeValue);
        }

        MonitoringStatus status = issues.isEmpty() ? MonitoringStatus.HEALTHY : MonitoringStatus.DEGRADED;
        String message = issues.isEmpty()
                ? "Worker monitoring metrics look healthy"
                : summarizeIssues(issues, "Some worker monitoring metrics are unavailable");
        return new WorkerMonitoringStatusResponse(status, message, workerUpValue, heartbeatAgeValue);
    }

    private TemporalMonitoringStatusResponse buildTemporalStatus(PrometheusMetricSample temporalClientUp) {
        if (!temporalClientUp.isAvailable()) {
            return new TemporalMonitoringStatusResponse(
                    MonitoringStatus.UNKNOWN,
                    summarizeIssues(
                            List.of("temporalClientUp: " + safeIssue(temporalClientUp.issue())),
                            "Temporal monitoring metrics are unavailable"),
                    null);
        }

        boolean clientUp = temporalClientUp.value() >= WORKER_UP_THRESHOLD;
        MonitoringStatus status = clientUp ? MonitoringStatus.HEALTHY : MonitoringStatus.DOWN;
        String message = clientUp
                ? "Temporal connectivity metric looks healthy"
                : "Temporal connectivity metric reports the worker as down";
        return new TemporalMonitoringStatusResponse(status, message, clientUp);
    }

    private String requestRateQuery() {
        return "(sum(rate(http_server_requests_seconds_count{application=\"" + applicationName + "\"}[1m]))"
                + " or vector(0)) * 60";
    }

    private String errorRateQuery() {
        return "("
                + "(sum(rate(http_server_requests_seconds_count{application=\"" + applicationName
                + "\",status=~\"5..\"}[5m])) or vector(0))"
                + " / clamp_min((sum(rate(http_server_requests_seconds_count{application=\"" + applicationName
                + "\"}[5m])) or vector(0)), 0.0001)"
                + ") * 100";
    }

    private String latencyP95Query() {
        return "histogram_quantile(0.95, sum(rate(http_server_requests_seconds_bucket{application=\""
                + applicationName
                + "\"}[5m])) by (le)) * 1000";
    }

    private MonitoringStatus combine(MonitoringStatus... statuses) {
        boolean hasDown = false;
        boolean hasDegraded = false;
        boolean hasUnknown = false;

        for (MonitoringStatus status : statuses) {
            if (status == MonitoringStatus.DOWN) {
                hasDown = true;
            } else if (status == MonitoringStatus.DEGRADED) {
                hasDegraded = true;
            } else if (status == MonitoringStatus.UNKNOWN) {
                hasUnknown = true;
            }
        }

        if (hasDown) {
            return MonitoringStatus.DOWN;
        }
        if (hasDegraded || hasUnknown) {
            return MonitoringStatus.DEGRADED;
        }
        return MonitoringStatus.HEALTHY;
    }

    private List<String> collectIssues(
            String firstLabel,
            PrometheusMetricSample firstSample,
            String secondLabel,
            PrometheusMetricSample secondSample
    ) {
        List<String> issues = new ArrayList<>();
        appendIssue(issues, firstLabel, firstSample);
        appendIssue(issues, secondLabel, secondSample);
        return issues;
    }

    private List<String> collectIssues(
            String firstLabel,
            PrometheusMetricSample firstSample,
            String secondLabel,
            PrometheusMetricSample secondSample,
            String thirdLabel,
            PrometheusMetricSample thirdSample
    ) {
        List<String> issues = collectIssues(firstLabel, firstSample, secondLabel, secondSample);
        appendIssue(issues, thirdLabel, thirdSample);
        return issues;
    }

    private List<String> collectIssues(
            String firstLabel,
            PrometheusMetricSample firstSample,
            String secondLabel,
            PrometheusMetricSample secondSample,
            String thirdLabel,
            PrometheusMetricSample thirdSample,
            String fourthLabel,
            PrometheusMetricSample fourthSample,
            String fifthLabel,
            PrometheusMetricSample fifthSample
    ) {
        List<String> issues = collectIssues(
                firstLabel,
                firstSample,
                secondLabel,
                secondSample,
                thirdLabel,
                thirdSample);
        appendIssue(issues, fourthLabel, fourthSample);
        appendIssue(issues, fifthLabel, fifthSample);
        return issues;
    }

    private void appendIssue(List<String> issues, String label, PrometheusMetricSample sample) {
        if (!sample.isAvailable()) {
            issues.add(label + ": " + safeIssue(sample.issue()));
        }
    }

    private String firstIssue(List<PrometheusMetricSample> samples, String fallback) {
        for (PrometheusMetricSample sample : samples) {
            if (StringUtils.hasText(sample.issue())) {
                return sample.issue();
            }
        }
        return fallback;
    }

    private String summarizeIssues(List<String> issues, String fallback) {
        return issues.isEmpty() ? fallback : String.join("; ", issues);
    }

    private String safeIssue(String issue) {
        return StringUtils.hasText(issue) ? issue : "unknown issue";
    }

    private Double round(Double value) {
        if (value == null) {
            return null;
        }
        return Math.round(value * 100.0d) / 100.0d;
    }
}
