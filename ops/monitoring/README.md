# Bukae Monitoring Stack

This stack provides the first operations page for the team:

- Prometheus collects API, host, container, GPU, and worker metrics.
- Grafana shows the one-page `Bukae Operations Overview` dashboard.
- Prometheus alert rules define the first API/GPU/worker alerts.

## Layout

```text
ops/monitoring/
  docker-compose.yml
  prometheus/
    prometheus.yml
    rules/bukae-alerts.yml
  grafana/
    provisioning/
    dashboards/bukae-overview.json
```

## Runtime Assumptions

- Run this stack on the API EC2 host, not on the GPU server.
- API server is reachable from the monitoring container at `host.docker.internal:8080`.
- Spring API should receive `APP_MONITORING_PROMETHEUS_BASE_URL=http://127.0.0.1:9090` so
  `/api/v1/admin/monitoring/summary` can read Prometheus locally.
- GPU metrics are initially expected through reverse SSH tunnels into the API EC2 host:
  - `host.docker.internal:19100` -> GPU `node_exporter`
  - `host.docker.internal:19400` -> GPU `dcgm-exporter`
  - `host.docker.internal:19808` -> `bukae-ai` worker metrics exporter
- Prometheus and Grafana bind to `127.0.0.1` by default. Expose them publicly only behind an explicit access-control layer.

## Start

```bash
cd ops/monitoring
GRAFANA_ADMIN_PASSWORD='<strong-password>' docker compose up -d
```

Optional:

```bash
PROMETHEUS_RETENTION_TIME=30d \
GRAFANA_BIND_ADDRESS=127.0.0.1 \
PROMETHEUS_BIND_ADDRESS=127.0.0.1 \
GRAFANA_ADMIN_PASSWORD='<strong-password>' \
docker compose up -d
```

## Check

```bash
docker compose ps
curl http://127.0.0.1:9090/-/ready
curl http://127.0.0.1:3000/api/health
```

For local access from your machine:

```bash
ssh -L 3000:127.0.0.1:3000 -L 9090:127.0.0.1:9090 <api-ec2-host>
```

Then open:

- Grafana: `http://127.0.0.1:3000`
- Prometheus targets: `http://127.0.0.1:9090/targets`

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

## Next Steps

1. Run GPU `node_exporter`, `dcgm-exporter`, and enable the `bukae-ai` worker metrics exporter.
2. Maintain the reverse SSH tunnels or replace the targets with private-network exporter addresses.
3. Wire Grafana Slack contact point.
4. Build the Bukae frontend `/admin/monitoring` page against
   `/api/v1/admin/monitoring/summary` without reimplementing Grafana panels.
