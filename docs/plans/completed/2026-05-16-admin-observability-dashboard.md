# 2026-05-16 Admin Observability Dashboard

## Status

- State: Active
- Owner: backend / infra / frontend contract
- Scope: API server, GPU worker server, Temporal runtime, Prometheus/Grafana metrics pipeline, Slack alerting, and Bukae admin monitoring page contract.
- Primary goal: Bukae 관리자 화면에서 API 서버와 GPU 서버 상태를 한 번에 확인하고, 리소스 임계치 초과 또는 worker 장애를 Slack으로 알림 받을 수 있게 한다.
- Non-goal: Public user-facing UI, non-admin access, direct SSH execution from the frontend, paid SaaS observability adoption.

## Problem

현재 운영자는 다음 정보를 한 화면에서 볼 수 없다.

- API 서버 요청 수, 에러율, latency, JVM/Hikari 상태.
- API Docker container CPU/memory/restart 상태.
- GPU 서버 CPU/RAM/disk/network 상태.
- GPU utilization, VRAM usage, temperature, power usage.
- `bukae-ai` Temporal worker와 Temporal server 생존 여부.
- benchmark/planning/generation 처리 실패율과 지연 추세.
- 리소스가 거의 다 찼을 때 Slack 알림.

또한 현재 Spring API는 Actuator가 있지만 `/actuator/health`만 노출되어 있고, `bukae-ai`는 로그와 latency trace 중심이며 Prometheus exporter가 없다. 관리자 페이지를 직접 서버 상태 조회 로직으로 만들면 구현은 빨라 보이지만, time-series 저장, 임계치 평가, 장애 감지, 알림 재시도, 대시보드 이력을 모두 직접 구현해야 하므로 운영 품질이 낮아진다.

## Target Architecture

현업 표준에 맞게 metric collection과 admin page를 분리한다.

```text
API EC2
  api-server
    /actuator/health
    /actuator/prometheus
  node_exporter
  cAdvisor
  Prometheus
  Grafana
  optional Alertmanager

GPU Server
  node_exporter
  dcgm-exporter
  bukae-ai worker metrics exporter
  Temporal server metrics or health probe
  reverse SSH tunnel or restricted SG path to API EC2 Prometheus

Prometheus
  scrapes API, API host, API container, GPU host, GPU, worker metrics

Grafana
  full dashboard
  alert rules
  Slack contact point

Spring Admin API
  /api/v1/admin/monitoring/summary
  reads Prometheus HTTP API
  returns curated status cards for Bukae page: prometheus, api, gpu, worker, temporal

Bukae Admin Page
  /admin/monitoring
  Spring-served admin HTML page backed by refresh-cookie admin check
  shows summary cards from /admin/monitoring/summary
```

### Key Decision

Prometheus/Grafana는 GPU 서버가 아니라 API EC2 쪽에 둔다.

이유:

- GPU 서버는 가끔 내려갈 수 있다. 모니터링 서버가 GPU에 있으면 GPU 장애 때 모니터링도 같이 사라진다.
- API EC2는 현재 배포/health gate 중심이고, 관리자 페이지와도 가까운 위치다.
- GPU 장애는 Prometheus target down으로 감지할 수 있다.

### Connectivity Decision

GPU exporter 접근은 두 가지 중 하나로 구현한다.

1. Preferred: Security Group allow-list
   - API EC2 private/public IP에서만 GPU exporter ports 접근 허용.
   - GPU 서버가 AWS 안에 있거나 보안그룹 제어가 가능하면 가장 단순하다.
2. Fallback: Reverse SSH tunnel from GPU to API EC2
   - GPU exporter는 `127.0.0.1`에 bind.
   - GPU 서버 systemd가 API EC2로 reverse tunnel을 유지.
   - Prometheus는 API EC2의 `127.0.0.1:19100`, `127.0.0.1:19400`, `127.0.0.1:19808` 등을 scrape.
   - GPU 서버가 내려가면 tunnel target이 down이 되어 alert 가능하다.

초기 구현은 보안 노출이 적은 reverse SSH tunnel 경로를 우선 검토한다. 단, GPU 서버와 API EC2가 같은 VPC/SG로 안전하게 묶일 수 있으면 allow-list 방식으로 단순화한다.

## Metrics Inventory

### API Server Metrics

Source: Spring Boot Actuator + Micrometer Prometheus registry.

Required:

- `http_server_requests_seconds_count`
- `http_server_requests_seconds_sum`
- HTTP status별 request count.
- endpoint별 p50/p95/p99 latency.
- 4xx/5xx rate.
- JVM heap/non-heap usage.
- GC pause.
- thread count.
- process CPU.
- Hikari active/idle/pending connection.
- Spring application health/readiness/liveness.

Implementation:

- Add `io.micrometer:micrometer-registry-prometheus`.
- Expose `/actuator/prometheus` only to internal Prometheus path.
- Keep `/actuator/health/**` public for Docker healthcheck if needed.
- Keep health details hidden in prod.

Security:

- Do not expose `/actuator/prometheus` publicly without protection.
- Preferred production pattern:
  - bind Prometheus scrape to localhost/internal network; or
  - protect endpoint with internal network and/or admin role.
- Do not include secrets, env vars, request payloads, or Authorization headers in metrics tags.

### API Host Metrics

Source: node_exporter on API EC2.

Required:

- CPU usage.
- memory usage.
- disk usage.
- inode usage.
- network RX/TX.
- system load.
- systemd process health if available.

### API Container Metrics

Source: cAdvisor.

Required:

- container CPU.
- container memory.
- restart count.
- filesystem usage.
- network usage.
- running/stopped status.

Target containers:

- `bukae-api-server`
- Prometheus
- Grafana
- cAdvisor

### GPU Host Metrics

Source: node_exporter on GPU server.

Required:

- CPU usage.
- RAM usage.
- disk usage, especially:
  - root filesystem
  - `/home/bukae`
  - temp directory used by `bukae-ai`
- network usage.
- load average.

### GPU Device Metrics

Source: NVIDIA DCGM exporter.

Required:

- GPU utilization.
- memory used/free/total.
- memory utilization.
- temperature.
- power usage.
- throttling reason if available.
- ECC/error counters if exposed.

Alert candidates:

- VRAM usage > 90% for 5 minutes.
- GPU utilization > 95% for 20 minutes with queue backlog rising.
- temperature > 80C for 5 minutes.
- exporter down for 2 minutes.

### Bukae AI Worker Metrics

Source: small Python Prometheus exporter in `bukae-ai`.

Required first version:

- worker process up: `bukae_worker_up`.
- Temporal connection up: `bukae_temporal_client_up`.
- last heartbeat timestamp: `bukae_worker_last_heartbeat_timestamp_seconds`.
- currently running activity count.
- completed activity count by type/status:
  - benchmark
  - intake/planning
  - generation
- failed activity count by category.
- activity duration histogram by type.
- Gemini call duration histogram.
- Gemini estimated cost counter if already available from logs/runtime data.
- benchmark source download failure count by platform/category.

Implementation options:

1. Minimal exporter process
   - `scripts/run_metrics_exporter.sh`
   - Python `prometheus_client.start_http_server(port)`
   - reads lightweight process state and exposes heartbeat.
2. In-worker embedded exporter
   - Temporal worker starts `/metrics` server in same process.
   - Simpler deployment, but exporter dies with worker. This is acceptable because `up == 0` is the alert signal.

Initial recommendation: embedded exporter plus systemd/process health metrics. If worker startup complexity grows, split it into a separate exporter process.

Initial environment variables:

```text
METRICS_ENABLED=true
METRICS_HOST=127.0.0.1
METRICS_PORT=9808
METRICS_HEARTBEAT_INTERVAL_SECONDS=15
```

Prometheus initially scrapes the worker endpoint through API EC2 reverse tunnel port `19808`.

### Temporal Runtime Metrics

Initial version:

- Treat Temporal server process alive as host/process health.
- Track worker heartbeat and activity success/failure counters.

Later version:

- Enable Temporal SDK/runtime metrics endpoint if practical.
- Track task queue backlog and activity schedule-to-start latency.

## Admin Page Product Requirements

### Route

Frontend target route:

```text
/admin/monitoring
```

Initial implementation is a Spring-served HTML page, not a Next.js page. It is
not placed under the common static resource locations. The controller verifies
the existing HttpOnly `refresh_token` cookie, checks that the user is active and
has `Role.ADMIN`, and only then returns the HTML resource.

The page calls:

```http
GET /admin/monitoring/summary
Cookie: refresh_token=<HttpOnly cookie>
```

This page-local summary endpoint repeats the same refresh-cookie admin check and
delegates to the Prometheus-backed summary service. The Bearer-token API remains
available for a future frontend-native page:

```http
GET /api/v1/admin/monitoring/summary
Authorization: Bearer <access-token-with-ROLE_ADMIN>
```

### Summary Cards

The first viewport should answer:

- API server is healthy or not.
- GPU server is healthy or not.
- Worker is processing or stale.
- Current API request rate.
- Current 5xx rate.
- API p95 latency.
- API CPU/memory.
- GPU utilization.
- GPU VRAM usage.
- GPU temperature.
- Disk usage.
- Active alerts.

### Sections

1. Overall Status
   - API: `healthy`, `degraded`, `down`, `unknown`
   - GPU: `healthy`, `degraded`, `down`, `unknown`
   - Worker: `healthy`, `stale`, `down`, `unknown`
   - Temporal: `healthy`, `degraded`, `down`, `unknown`

2. API Runtime
   - request rate graph.
   - latency p95/p99.
   - 4xx/5xx rate.
   - JVM heap.
   - Hikari pool.

3. GPU Runtime
   - GPU utilization gauge.
   - VRAM used/total.
   - temperature.
   - power draw.
   - host CPU/RAM/disk.

4. Workflow Runtime
   - activity success/failure counts.
   - latest benchmark/planning/generation duration.
   - failure categories.
   - worker heartbeat age.

5. Alerts
   - active alert count.
   - severity.
   - startedAt.
   - description.
   - link to Grafana panel.

6. External Links
   - Grafana dashboard.
   - Prometheus targets.
   - Temporal UI if exposed internally.

### UI Rules

- This is an operational dashboard, not a marketing page.
- Keep it dense, scannable, and stable.
- Use cards only for metric tiles or repeated alert rows.
- Use charts for time-series and gauges for resource saturation.
- Avoid huge hero sections, decorative gradients, or explanatory text blocks.
- Use color only for status:
  - green: healthy
  - yellow: warning
  - red: critical
  - gray: unknown

## Backend Admin API Contract

### Endpoint

```http
GET /api/v1/admin/monitoring/summary
Authorization: Bearer <access-token-with-ROLE_ADMIN>
```

### Response Shape

```json
{
  "generatedAt": "2026-05-16T16:30:00+09:00",
  "overallStatus": "DEGRADED",
  "prometheus": {
    "status": "HEALTHY",
    "message": "Prometheus query API reachable"
  },
  "api": {
    "status": "HEALTHY",
    "message": "API monitoring metrics look healthy",
    "requestRatePerMinute": 128.4,
    "errorRate5xxPercent": 0.2,
    "latencyP95Ms": 342.0
  },
  "gpu": {
    "status": "DEGRADED",
    "message": "GPU memory or temperature crossed the warning threshold",
    "hostUp": true,
    "exporterUp": true,
    "utilizationPercent": 88.0,
    "memoryUsedPercent": 91.2,
    "temperatureCelsius": 74.0
  },
  "worker": {
    "status": "HEALTHY",
    "message": "Worker monitoring metrics look healthy",
    "workerUp": true,
    "heartbeatAgeSeconds": 5.0
  },
  "temporal": {
    "status": "HEALTHY",
    "message": "Temporal connectivity metric looks healthy",
    "clientUp": true
  }
}
```

The full time-series panels, alert timeline, and detailed host/container graphs live in Grafana. The Bukae admin page should show summary cards from this API and link to Grafana for drill-down.

### Backend Implementation

- Add `AdminMonitoringController`.
- Add `MonitoringSummaryService`.
- Add `PrometheusQueryClient`.
- Add DTOs under `admin` or `monitoring` package.
- Use short timeout, e.g. 1.5s to 2s.
- Fail partial sections independently:
  - If GPU metrics are unavailable, return `gpu.status = DOWN` or `UNKNOWN`.
  - Do not fail the whole endpoint unless authorization or API server itself fails.
- Cache summary for 5-15 seconds with Caffeine to avoid Prometheus query bursts.
- Return only curated numeric data; never proxy arbitrary Prometheus queries from frontend.

### Prometheus Queries

Initial query examples:

```promql
sum(rate(http_server_requests_seconds_count[1m])) * 60
```

```promql
sum(rate(http_server_requests_seconds_count{status=~"5.."}[5m]))
/
sum(rate(http_server_requests_seconds_count[5m]))
* 100
```

```promql
histogram_quantile(
  0.95,
  sum(rate(http_server_requests_seconds_bucket[5m])) by (le)
)
```

```promql
100 * (1 - avg(rate(node_cpu_seconds_total{mode="idle", job="gpu-node"}[5m])))
```

```promql
100 * DCGM_FI_DEV_FB_USED / (DCGM_FI_DEV_FB_USED + DCGM_FI_DEV_FB_FREE)
```

Exact metric names must be confirmed after exporter installation because DCGM field names depend on exporter version/config.

## Security Model

### Admin Authorization

- `/api/v1/admin/**` already requires `ROLE_ADMIN`.
- Monitoring endpoint must stay under `/api/v1/admin/monitoring/**`.
- Frontend should not rely only on admin email allow-list. Backend authorization is final.

### Network Exposure

- Prometheus and Grafana must not be public by default.
- Options:
  - bind to localhost and access via SSH tunnel;
  - restrict with security group to admin IP;
  - place behind reverse proxy with OAuth/basic auth later.
- Exporters should not be public internet endpoints.
- GPU exporter ports should be private or tunneled.

### Secrets

- Do not expose environment variables through admin API.
- Do not expose Prometheus arbitrary query API to frontend users.
- Do not log Prometheus credentials if later added.

## Alerting Rules

### Critical

- API down for 1 minute.
- API health readiness down for 1 minute.
- API 5xx rate > 5% for 5 minutes and request volume > 20/min.
- API p95 latency > 3000ms for 5 minutes.
- GPU server exporter down for 2 minutes.
- `bukae-ai` worker heartbeat stale > 120 seconds.
- disk usage > 90%.
- GPU temperature > 85C for 5 minutes.

### Warning

- API p95 latency > 1500ms for 5 minutes.
- GPU VRAM usage > 90% for 5 minutes.
- GPU utilization > 95% for 20 minutes.
- host memory usage > 85% for 10 minutes.
- disk usage > 80%.
- activity failure rate > 10% over 10 minutes.
- Gemini cost/rate abnormal spike if metrics are added.

### Alert Delivery

- Preferred: Grafana Alerting Slack contact point.
- Alternative: Alertmanager Slack receiver.
- Spring `SlackWebhookService` remains for application exception alerts, not infrastructure metric alerts.

## Implementation Phases

### Phase 1 - Metrics Pipeline Baseline

Backend:

- Add Prometheus Micrometer registry dependency.
- Expose `/actuator/prometheus`.
- Keep `/actuator/health/**` healthcheck-compatible.
- Ensure Spring Security does not publicly expose sensitive actuator endpoints.
- Add test or smoke validation that prod Logback and actuator config can boot.

Infra:

- Add `ops/monitoring/docker-compose.yml` or equivalent deployment manifest for:
  - Prometheus
  - Grafana
  - node_exporter on API host
  - cAdvisor on API host
- Add `prometheus.yml`.
- Add retention policy, e.g. 15 days initially.
- Add documented systemd service or Docker restart policy.

Validation:

```bash
cd api-server && ./gradlew test bootJar
curl http://127.0.0.1:8080/actuator/prometheus
curl http://127.0.0.1:9090/-/ready
```

### Phase 2 - GPU Exporters

GPU server:

- Install/run node_exporter.
- Install/run NVIDIA DCGM exporter.
- Decide connectivity:
  - SG allow-list; or
  - reverse SSH tunnel.
- Add systemd services:
  - `bukae-node-exporter.service`
  - `bukae-dcgm-exporter.service`
  - optional `bukae-metrics-tunnel.service`

Prometheus:

- Add GPU scrape jobs:
  - `gpu-node`
  - `gpu-dcgm`
  - `bukae-ai-worker`

Validation:

```bash
curl http://127.0.0.1:19100/metrics
curl http://127.0.0.1:19400/metrics
```

or, if SG allow-list:

```bash
curl http://<gpu-private-ip>:9100/metrics
curl http://<gpu-private-ip>:9400/metrics
```

### Phase 3 - Bukae AI Worker Metrics

`bukae-ai`:

- Add `prometheus_client` dependency if not already present.
- Add worker metrics module:
  - counters for activity completions/failures.
  - histograms for activity duration.
  - gauges for worker up/heartbeat/running activities.
  - gauges/counters for Gemini call latency/cost if low-risk.
- Start exporter from Temporal worker startup.
- Add env vars:
  - `METRICS_ENABLED=true`
  - `METRICS_HOST=127.0.0.1`
  - `METRICS_PORT=9808`

Deployment:

- Update GPU `.env` manually because it is runtime state.
- Commit code locally, push, then GPU `git pull` per `bukae-ai` operating rule.

Validation:

```bash
curl http://127.0.0.1:9808/metrics
```

### Phase 4 - Grafana Dashboards

Create dashboards:

1. Bukae Overview
   - API health.
   - GPU health.
   - worker health.
   - active alerts.

2. API Server
   - request rate.
   - status code distribution.
   - latency p95/p99.
   - JVM memory/GC/thread.
   - Hikari pool.

3. GPU Worker
   - GPU utilization.
   - VRAM.
   - temperature/power.
   - host CPU/RAM/disk.
   - worker activity throughput/failure.

4. Workflow
   - benchmark/planning/generation activity duration.
   - failure categories.
   - Temporal worker heartbeat.

Provisioning:

- Store dashboard JSON in repository if practical:
  - `ops/monitoring/grafana/dashboards/bukae-overview.json`
  - `ops/monitoring/grafana/provisioning/...`

### Phase 5 - Alert Rules

Implement alert rules:

- API down.
- API high 5xx.
- API high latency.
- GPU server down.
- GPU VRAM high.
- GPU temp high.
- worker heartbeat stale.
- disk high.

Connect Slack:

- Use Grafana contact point or Alertmanager receiver.
- Alert message should include:
  - service
  - severity
  - metric value
  - threshold
  - startedAt
  - dashboard link

### Phase 6 - Admin Monitoring Summary API

Backend:

- Add Prometheus query client.
- Add summary service and DTOs.
- Add admin endpoint:

```text
GET /api/v1/admin/monitoring/summary
```

Configuration:

- `APP_MONITORING_PROMETHEUS_BASE_URL`
- `APP_MONITORING_PROMETHEUS_TIMEOUT_MILLIS`
- Later optional: `APP_MONITORING_GRAFANA_DASHBOARD_URL`
- Later optional: `APP_MONITORING_SUMMARY_CACHE_SECONDS`

Behavior:

- Return partial status if one target is down.
- Mark stale metrics as `UNKNOWN` or `DOWN`.
- Include links to Grafana for deep dive.
- Do not expose raw Prometheus query execution to clients.

Tests:

- unauthorized user cannot access.
- non-admin user cannot access.
- admin user can access.
- Prometheus timeout returns partial degraded response.
- target down maps to `DOWN`.

### Phase 7 - Frontend Admin Page Contract

Frontend repository:

- Likely target app: `bukae_client/apps/bukae_analyze`.
- Route candidate: `apps/bukae_analyze/app/(shell)/admin/monitoring/page.tsx`.
- Frontend work must be done by frontend owner or in a separate approved task.
- Current first version is served by Spring at `/admin/monitoring`, so a Next.js
  route is not required for the initial operations page.

Frontend API integration:

- Call `GET /api/v1/admin/monitoring/summary`.
- Use existing auth/session API client.
- Poll every 15-30 seconds.
- Avoid polling every second.
- Show stale state when refresh fails.
- Provide link to Grafana for deep detail.

UI acceptance:

- Admin-only route.
- Responsive but desktop-first.
- Metric tiles do not resize due to changing values.
- Red/yellow/green statuses are readable.
- No large marketing hero.

## File Change Plan

### `bukae-backend`

Expected files:

- `api-server/build.gradle`
  - add Prometheus registry.
- `api-server/src/main/resources/application.properties`
  - shared management defaults.
- `api-server/src/main/resources/application-prod.properties`
  - prod actuator/monitoring properties.
- `api-server/src/main/java/com/java/bukae/monitoring/...`
  - controller/service/client/DTOs.
- `api-server/src/test/java/com/java/bukae/monitoring/...`
  - security and service tests.
- `ops/monitoring/...` or `docs/operations/...`
  - Prometheus/Grafana deployment assets.
- `.github/workflows/deploy-api.yml`
  - add monitoring env vars only when backend admin summary is implemented.

### `bukae-ai`

Expected files:

- `requirements.txt`
  - add `prometheus-client` if missing.
- `src/utils/settings.py`
  - metrics env vars.
- `src/utils/metrics.py` or `src/platform/monitoring/...`
  - worker metrics.
- `src/platform/temporal_worker.py`
  - start exporter when enabled.
- `scripts/run_temporal_worker.sh`
  - document env usage if needed.
- `docs/operations/gpu-server-deployment.md`
  - add exporter and metrics rollout notes.

### `bukae_client`

Do not edit without approval. Document only:

- desired route.
- endpoint contract.
- polling interval.
- DTO shape.
- Grafana deep-link behavior.

## Environment Variables

### API Server

```text
APP_MONITORING_PROMETHEUS_BASE_URL=http://127.0.0.1:9090
APP_MONITORING_PROMETHEUS_TIMEOUT_MILLIS=1500
# Later optional:
# APP_MONITORING_GRAFANA_DASHBOARD_URL=http://<internal-grafana>/d/bukae-overview
# APP_MONITORING_SUMMARY_CACHE_SECONDS=10
```

### GPU Worker

```text
METRICS_ENABLED=true
METRICS_HOST=127.0.0.1
METRICS_PORT=9808
METRICS_HEARTBEAT_INTERVAL_SECONDS=15
```

### Prometheus

```text
PROMETHEUS_RETENTION_TIME=15d
```

## Risks

### Risk: Exposing Metrics Publicly

Metrics can reveal endpoint names, host names, resource pressure, and operational behavior.

Mitigation:

- Do not expose Prometheus/Grafana/exporters publicly.
- Restrict scrape endpoints to localhost/internal networks.
- Frontend only receives curated admin summary.

### Risk: GPU Server Down Breaks Metrics

If GPU server is down, metrics cannot be scraped.

Mitigation:

- Prometheus remains on API EC2.
- Alert on target down.
- Admin page shows GPU status `DOWN`.

### Risk: Admin Page Becomes a Second Grafana

Rebuilding Grafana inside Bukae will slow delivery and reduce quality.

Mitigation:

- Bukae page shows summary only.
- Grafana remains deep-dive UI.

### Risk: High Cardinality Metrics

Using user IDs, project IDs, URLs, or prompts as labels can overload Prometheus.

Mitigation:

- Labels limited to stable low-cardinality dimensions:
  - activity type
  - status
  - failure category
  - route pattern
  - host/job
- Never label by project ID, user email, raw URL, prompt text, or exception message.

### Risk: Alert Noise

Too many low-signal alerts will be ignored.

Mitigation:

- Start with small critical alert set.
- Add warning alerts after dashboard stabilizes.
- Use for-duration windows.
- Keep 4xx app errors out of infra alerts.

## Verification Checklist

Metrics:

- [x] `/actuator/prometheus` exposes API metrics.
- [x] Prometheus targets page shows API target up.
- [x] API node_exporter target up.
- [x] API cAdvisor target up.
- [x] GPU node_exporter target up.
- [x] GPU DCGM target up.
- [x] `bukae-ai` worker metrics target up.

Alerts:

- [x] Slack alert path covered by unit test and runtime webhook configuration.
- [x] GPU exporter down alert rule is provisioned.
- [x] worker heartbeat stale alert rule is provisioned.
- [x] disk high alert query is valid.

Backend:

- [x] `/api/v1/admin/monitoring/summary` rejects non-admin user in controller test.
- [x] `/api/v1/admin/monitoring/summary` rejects anonymous user in controller test.
- [x] `/api/v1/admin/monitoring/summary` returns summary for admin user in controller test.
- [x] Prometheus unavailable samples map to partial degraded response in service test.
- [x] Prometheus unavailable/timeout-like sample path is covered at service boundary.

Frontend contract:

- [x] Frontend receives documented stable DTO.
- [x] Spring-served page can poll every 30 seconds.
- [x] Grafana dashboard and Explore links are included in the Spring-served admin page.

Deployment:

- [x] API deploy still passes Docker health gate.
- [x] Prometheus/Grafana restart policy enabled.
- [x] GPU exporter services restart on failure.

## Rollout Order

1. Enable API Prometheus metrics and internal scrape.
2. Deploy Prometheus/Grafana on API EC2.
3. Add API host/container exporters.
4. Add GPU node/DCGM exporters.
5. Add `bukae-ai` worker metrics.
6. Create Grafana dashboards.
7. Add Slack alert rules.
8. Add Spring admin monitoring summary API.
9. Hand frontend the `/admin/monitoring` contract.
10. Implement Bukae admin page after backend contract stabilizes.

## Completion Criteria

- API/GPU/worker metrics are visible in Grafana.
- Slack receives critical infrastructure alerts.
- GPU server down is visible without logging into GPU server.
- API server resource pressure is visible without SSH.
- Admin-only Bukae monitoring summary endpoint exists and is protected.
- Frontend has a documented DTO and route contract.
- No public exposure of raw Prometheus/Grafana/exporter endpoints.

## Completion Notes

Completed on 2026-05-16.

- API image `92ea23afc62e6a1a49e5a0e1550ff8545e8dc69c` deployed and Docker health is `healthy`.
- `/admin/monitoring` remains protected; unauthenticated request returns `401`.
- Spring-served admin page now includes Grafana dashboard/Explore redirect links.
- Metrics summary and monitoring controller/service tests pass.
- Log alerting uses Spring-managed Loki queries with the existing Slack webhook path.

## References

- Spring Boot Actuator metrics and Prometheus registry: https://docs.spring.io/spring-boot/reference/actuator/metrics.html
- Spring Boot Actuator endpoint exposure/security: https://docs.spring.io/spring-boot/reference/actuator/endpoints.html
- Prometheus node_exporter guide: https://prometheus.io/docs/guides/node-exporter/
- Prometheus cAdvisor guide: https://prometheus.io/docs/guides/cadvisor/
- NVIDIA DCGM exporter documentation: https://docs.nvidia.com/datacenter/dcgm/latest/gpu-telemetry/dcgm-exporter.html
- Grafana alerting contact points: https://grafana.com/docs/grafana/latest/alerting/fundamentals/notifications/contact-points/
