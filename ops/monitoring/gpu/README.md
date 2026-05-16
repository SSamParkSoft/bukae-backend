# GPU Log Collector

This directory contains the GPU-side Grafana Alloy configuration used to ship
`bukae-ai` and Temporal logs to Loki running on the API EC2 monitoring stack.

## Runtime Layout

Copy the files to the GPU server:

```text
/home/bukae/monitoring/alloy/config.alloy
/home/bukae/monitoring/start-metrics-stack.sh
/home/bukae/monitoring/start-log-collector.sh
```

Install the Alloy binary at:

```text
/home/bukae/monitoring/bin/alloy
```

The startup script writes runtime state under:

```text
/home/bukae/monitoring/alloy/data
/home/bukae/monitoring/logs/alloy.log
/home/bukae/monitoring/run/alloy.pid
```

## Loki Tunnel

The config pushes logs to:

```text
http://127.0.0.1:13100/loki/api/v1/push
```

That local port should be backed by a reverse SSH tunnel to Loki on API EC2.
Do not expose Loki publicly.

`start-metrics-stack.sh` maintains both the existing GPU metrics tunnels and
the local Loki push tunnel:

```text
127.0.0.1:13100 -> API EC2 127.0.0.1:3100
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

Grafana Loki queries:

```logql
{service="bukae-ai-worker", host_role="gpu"}
{service="temporal-server", host_role="gpu"}
{service="monitoring", host_role="gpu"}
```
