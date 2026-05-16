# GPU Log Collector

This directory contains the GPU-side Grafana Alloy configuration used to ship
`bukae-ai` and Temporal logs to Loki running on the API EC2 monitoring stack.

## Runtime Layout

Copy the files to the GPU server:

```text
/home/bukae/monitoring/alloy/config.alloy
/home/bukae/monitoring/start-metrics-stack.sh
/home/bukae/monitoring/start-log-collector.sh
/home/bukae/monitoring/rotate-logs.sh
```

Install the Alloy binary at:

```text
/home/bukae/monitoring/bin/alloy
```

The startup script writes runtime state under:

```text
/home/bukae/monitoring/alloy/data
/home/bukae/monitoring/logs/alloy.log
/home/bukae/monitoring/logs/node-exporter.log
/home/bukae/monitoring/gpu-metrics.log
/home/bukae/monitoring/run/alloy.pid
```

## Loki Tunnel

The config pushes logs to:

```text
http://127.0.0.1:13100/loki/api/v1/push
```

That local port should be backed by a reverse SSH tunnel to Loki on API EC2.
Do not expose Loki publicly.

`start-metrics-stack.sh` maintains the local GPU exporters, reverse metrics
tunnels, and the local Loki push tunnel. It runs `node_exporter` as a user-space
process under `/home/bukae/monitoring/bin` and uses the existing Python
`bukae_gpu_metrics_exporter.py` for NVIDIA metrics:

```text
127.0.0.1:9100  -> node_exporter
127.0.0.1:9400  -> bukae_gpu_metrics_exporter
127.0.0.1:13100 -> API EC2 127.0.0.1:3100
API EC2 0.0.0.0:19100 -> GPU 127.0.0.1:9100
API EC2 0.0.0.0:19400 -> GPU 127.0.0.1:9400
API EC2 0.0.0.0:19808 -> GPU 127.0.0.1:9808
```

## Start

```bash
chmod +x /home/bukae/monitoring/start-log-collector.sh
/home/bukae/monitoring/start-metrics-stack.sh
/home/bukae/monitoring/start-log-collector.sh
```

Optional reboot hook:

```bash
(crontab -l 2>/dev/null | grep -v 'bukae-gpu-log-collector'; \
  echo '@reboot /home/bukae/monitoring/start-log-collector.sh # bukae-gpu-log-collector') | crontab -
```

## Check

```bash
tail -n 80 /home/bukae/monitoring/logs/alloy.log
curl -fsS http://127.0.0.1:12345/-/ready
curl -fsS http://127.0.0.1:13100/ready
```

Run the bundled runtime check after starting the metrics and log collector:

```bash
cd /home/bukae/monitoring
./check-runtime.sh
```

The script verifies:

- Worker and Temporal log files exist.
- Alloy is running.
- The local Loki push tunnel is ready.
- Worker, node exporter, and DCGM exporter metrics endpoints return expected metrics.

If one of the exporter endpoints is intentionally disabled, override that URL to the
actual local endpoint before running the check. A failure is expected to be treated as
a concrete runtime blocker because Prometheus on the API host depends on these local
GPU endpoints through reverse tunnels.

Grafana Loki queries:

```logql
{service="bukae-ai-worker", host_role="gpu"}
{service="temporal-server", host_role="gpu"}
{service="monitoring", host_role="gpu"}
```

## Local Log Rotation

GPU-side helper logs are plain files because these processes run in user space
instead of Docker:

```text
/home/bukae/monitoring/logs/alloy.log
/home/bukae/monitoring/logs/node-exporter.log
/home/bukae/monitoring/gpu-metrics.log
```

Run rotation manually or from cron:

```bash
/home/bukae/monitoring/rotate-logs.sh
```

Defaults:

```text
GPU_MONITORING_LOG_MAX_BYTES=52428800
GPU_MONITORING_LOG_MAX_FILES=5
```

The script uses a copytruncate-style rotation so long-running exporters keep
writing to the same file path. Loki remains the search layer; these files are
only short local buffers for immediate diagnostics.
