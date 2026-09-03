# Bukae Monitoring Stack

This stack provides the first operations page for the team:

- Prometheus collects API, host, container, GPU, and worker metrics.
- Grafana shows operations, logs, product funnel, and AI cost/quality dashboards.
- Prometheus alert rules define the first API/GPU/worker alerts.
- Loki stores recent API/GPU/worker logs for search in Grafana.
- Grafana Alloy ships API Docker logs and Nginx monitoring-domain logs to Loki.
  GPU-side Alloy ships worker and Temporal file logs through a secure tunnel.

## Layout

```text
ops/monitoring/
  docker-compose.yml
  prometheus/
    prometheus.yml
    rules/bukae-alerts.yml
  loki/
    loki.yml
  alloy/
    api.alloy
  grafana/
    provisioning/
    dashboards/bukae-overview.json
    dashboards/bukae-logs.json
    dashboards/bukae-product-funnel.json
    dashboards/bukae-ai-quality.json
  runbooks/
    high-api-disk-usage.md
    high-api-memory.md
    worker-down.md
    llm-validation-failure-spike.md
    benchmark-source-failure-spike.md
  gpu/
    alloy-gpu.alloy
    start-log-collector.sh
    start-metrics-stack.sh
    README.md
  bukae_tcp_forwarder.py
  start-forwarders.sh
  systemd/
    bukae-tcp-forwarder@.service
```

## Runtime Assumptions

- Run this stack on the Lightsail API host, not on the GPU worker host.
- The self-hosted monitoring workflow installs immutable checkout assets at
  `/usr/local/lib/bukae/monitoring`. It is independent from API and AI rollout.
- Keep the Grafana bootstrap settings only in
  `/etc/bukae-monitoring/compose.env` (`root:root`, mode `0600`). It must contain
  `GRAFANA_ADMIN_USER=bukae-admin` and `GRAFANA_ADMIN_PASSWORD`; do not place
  either value in API/AI runtime env files or GitHub Actions secrets.
- API server actuator metrics are reachable from the monitoring container at `host.docker.internal:18080`.
  The API process itself should stay bound to localhost; the API EC2 host runs a local forwarder from
  `172.17.0.1:18080` to `127.0.0.1:8080` for Prometheus only.
- Spring API should receive `APP_MONITORING_PROMETHEUS_BASE_URL=http://127.0.0.1:9090` so
  `/api/v1/admin/monitoring/summary` can read Prometheus locally.
- Spring API should receive `APP_MONITORING_LOKI_BASE_URL=http://127.0.0.1:3100` when
  scheduled log alerts are enabled.
- `/admin/monitoring` Grafana links use `APP_MONITORING_GRAFANA_BASE_URL`. Keep it
  as `http://127.0.0.1:3000` for SSH-tunnel access, or set it to a protected Grafana URL later.
- API/GPU metrics are initially expected through local forwarders and reverse SSH tunnels into the API EC2 host:
  - `host.docker.internal:18080` -> API `127.0.0.1:8080/actuator/prometheus`
  - `host.docker.internal:19100` -> GPU `node_exporter`
  - `host.docker.internal:19400` -> GPU `dcgm-exporter`
  - `host.docker.internal:19808` -> `bukae-ai` worker metrics exporter
- The API metrics forwarder uses `/home/ubuntu/monitoring/forwarder-18080.env`
  to map external port `18080` to local API port `8080`; the GPU forwarders keep
  the same source and target port.
- Prometheus and Grafana bind to `127.0.0.1` by default. Expose them publicly only behind an explicit access-control layer.
- Loki binds to `127.0.0.1` by default. Do not expose it publicly without authentication or a restricted private network.
- API-side Alloy reads Docker logs through the local Docker socket and forwards only Bukae monitoring/API containers.
- API-side Alloy also reads `/var/log/nginx/monitoring_access.log` and
  `/var/log/nginx/monitoring_error.log` as file logs. Keep those files under
  OS logrotate control.
- GPU-side Alloy is expected to push to Loki through a local tunnel endpoint at `127.0.0.1:13100`.

## Start

```bash
sudo /usr/local/sbin/bukae-deploy-monitoring
```

Optional:

```bash
sudo docker compose \
  --env-file /etc/bukae-monitoring/compose.env \
  --project-name bukae-monitoring \
  --file /usr/local/lib/bukae/monitoring/docker-compose.yml up -d
```

## Check

```bash
docker compose ps
curl http://127.0.0.1:9090/-/ready
curl http://127.0.0.1:3000/api/health
curl http://127.0.0.1:3100/ready
```

Run the bundled smoke check on the API EC2 host after deployment or after changing
the GPU tunnels:

```bash
cd /home/ubuntu/monitoring
./smoke-check.sh
```

The script verifies:

- Spring API health is reachable.
- `/admin/monitoring` is not publicly readable without authentication.
- Prometheus, Grafana, and Loki local endpoints are up.
- Prometheus has samples for API, GPU, and worker scrape targets.
- Prometheus query API accepts product/AI metric-family queries.
- Loki query API can read API, monitoring, and Nginx log streams.
- Required Grafana dashboard JSON files exist.
- API-side Alloy config contains the Nginx file log sources.
- `bukae-api-server` Docker logs have a bounded `json-file` rotation policy.

Override endpoints only when the stack is installed somewhere else:

```bash
API_BASE_URL=http://127.0.0.1:8080 \
PROMETHEUS_URL=http://127.0.0.1:9090 \
GRAFANA_URL=http://127.0.0.1:3000 \
LOKI_URL=http://127.0.0.1:3100 \
./smoke-check.sh
```

For local access from your machine:

```bash
ssh -L 3000:127.0.0.1:3000 -L 9090:127.0.0.1:9090 -L 3100:127.0.0.1:3100 <api-ec2-host>
```

Then open:

- Grafana: `http://127.0.0.1:3000`
- Prometheus targets: `http://127.0.0.1:9090/targets`
- Loki readiness: `http://127.0.0.1:3100/ready`
- Spring admin summary: `/admin/monitoring`

`/admin/monitoring` contains guarded redirect links for the main Grafana log dashboard
and high-signal Explore filters. The Spring controller checks the admin refresh session
before redirecting to Grafana.

## Log Collection

API EC2 logs are collected by `bukae-alloy-api` from Docker container logs and
monitoring-domain Nginx file logs.
All API and monitoring containers should keep Docker logs bounded with
`json-file` rotation. The API deploy workflow sets:

```text
--log-driver json-file
--log-opt max-size=50m
--log-opt max-file=5
```

The monitoring compose stack applies the same default through:

```text
DOCKER_LOG_MAX_SIZE=50m
DOCKER_LOG_MAX_FILE=5
```

This protects the EC2 root volume while preserving enough recent local context
for `docker logs --tail ...`. Longer-term log search belongs in Loki, not in
unbounded Docker log files.

Primary Docker log labels:

```text
env="prod"
service="api-server" | "monitoring"
host_role="api"
host="api-ec2"
source="docker"
log_type="application" | "monitoring"
```

Primary Nginx log labels:

```text
env="prod"
service="nginx"
host_role="api"
host="api-ec2"
source="file"
log_type="access" | "error"
```

GPU logs are collected by the user-space config under `gpu/`.

Primary labels:

```text
env="prod"
service="bukae-ai-worker" | "temporal-server" | "monitoring"
host_role="gpu"
host="aigpu66"
source="file"
log_type="worker" | "temporal" | "metrics-helper"
```

Do not promote high-cardinality fields such as `traceId`, `project_id`,
`workflow_id`, `run_id`, or `userEmail` to Loki labels. Keep them in the log
body and search with LogQL text filters.

Useful queries:

```logql
{service="api-server"} |= "ERROR"
{service="nginx", log_type="access"}
{service="nginx", log_type="error"} |~ "(?i)(error|failed|upstream)"
{service="bukae-ai-worker", host_role="gpu"} |= "실패"
{service="bukae-ai-worker"} |= "planning_pt1_failed"
{service="bukae-ai-worker"} |= "GeminiClient"
{service="temporal-server", host_role="gpu"}
```

Loki API check:

```bash
curl -G 'http://127.0.0.1:3100/loki/api/v1/query' \
  --data-urlencode 'query={service="api-server"}'
```

## Log Alerting

The API server can evaluate high-signal Loki metric queries and send Slack alerts through
the existing `SlackWebhookService`.

Runtime variables:

```bash
APP_MONITORING_LOKI_BASE_URL=http://127.0.0.1:3100
APP_MONITORING_LOKI_TIMEOUT_MILLIS=1500
APP_MONITORING_GRAFANA_BASE_URL=http://127.0.0.1:3000
APP_MONITORING_LOG_ALERT_ENABLED=true
APP_MONITORING_LOG_ALERT_INTERVAL_MS=300000
APP_MONITORING_LOG_ALERT_COOLDOWN_MINUTES=30
```

Initial alert rules:

```logql
sum(count_over_time(({service="api-server"} |= "ERROR")[5m]))
sum(count_over_time(({service="bukae-ai-worker"} |= "실패")[10m]))
sum(count_over_time(({service="bukae-ai-worker"} |= "planning_pt1_failed")[10m]))
sum(count_over_time(({service="bukae-ai-worker"} |= "느린 Gemini 호출")[10m]))
sum(count_over_time(({service="temporal-server"} |~ "(?i)(error|failed|failure|panic|fatal|exception)" != "Project workflow" != "Completing activity as failed" != "Activity task failed")[10m]))
```

Keep thresholds conservative, but keep Temporal server alerts focused on runtime
health rather than expected application workflow failures. If alert volume is noisy,
raise the threshold or extend `APP_MONITORING_LOG_ALERT_COOLDOWN_MINUTES` before
adding broader text filters.

## GPU Worker Metrics

On the GPU server, enable the embedded `bukae-ai` worker exporter:

```bash
METRICS_ENABLED=true
METRICS_HOST=127.0.0.1
METRICS_PORT=9808
METRICS_HEARTBEAT_INTERVAL_SECONDS=15
```

The Prometheus config assumes a reverse tunnel from API EC2 port `19808` to GPU
`127.0.0.1:9808`. If direct private networking is used instead, update
`prometheus/prometheus.yml`.

API EC2 exposes GPU-side tunnel endpoints to Docker containers through lightweight
systemd-managed TCP forwarders:

```text
172.17.0.1:19100 -> 127.0.0.1:19100
172.17.0.1:19400 -> 127.0.0.1:19400
172.17.0.1:19808 -> 127.0.0.1:19808
```

Register or repair them on the API EC2 host:

```bash
cd /home/ubuntu/monitoring
./start-forwarders.sh
systemctl status bukae-tcp-forwarder@19100.service
systemctl status bukae-tcp-forwarder@19400.service
systemctl status bukae-tcp-forwarder@19808.service
```

Each forwarder is `Restart=always`, so a connection reset from Prometheus should
not permanently drop the scrape target.

## Product and AI Metrics

Spring exports DB-backed rolling-window aggregates to Prometheus. The default
window is 60 minutes and can be tuned with:

```bash
APP_OBSERVABILITY_METRICS_ENABLED=true
APP_OBSERVABILITY_METRICS_WINDOW_MINUTES=60
APP_OBSERVABILITY_METRICS_REFRESH_INTERVAL_MS=60000
APP_OBSERVABILITY_METRICS_INITIAL_DELAY_MS=15000
```

Primary metric families:

```text
bukae_product_events_window_total
bukae_product_events_by_step_window_total
bukae_product_events_by_category_window_total
bukae_ai_events_window_total
bukae_ai_events_by_prompt_window_total
bukae_ai_events_by_model_window_total
bukae_ai_failures_window_total
bukae_ai_estimated_cost_usd_window_total
bukae_ai_tokens_window_total
bukae_ai_cache_hit_ratio_window
bukae_ai_latency_ms_percentile_window
```

The dashboards intentionally use aggregate metrics rather than raw prompt,
response, cookie, token, request-body, or form-body storage.

## Runbooks

Runbooks live under `runbooks/` and are written for direct incident response:

- `high-api-disk-usage.md`
- `high-api-memory.md`
- `worker-down.md`
- `llm-validation-failure-spike.md`
- `benchmark-source-failure-spike.md`

## Next Steps

1. Run GPU `start-metrics-stack.sh` so `node_exporter`, the GPU exporter, and reverse tunnels are up.
2. Maintain the reverse SSH tunnels or replace the targets with private-network exporter addresses.
3. Maintain the GPU Loki push tunnel from `127.0.0.1:13100` to API EC2 Loki.
4. Optionally migrate Spring-managed log alerts to Grafana-managed alerting once a stable contact point secret policy exists.
