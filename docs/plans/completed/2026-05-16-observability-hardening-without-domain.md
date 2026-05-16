# Observability Hardening Without Public Domain

Date: 2026-05-16

Status: completed

## Scope

Proceed with monitoring hardening that does not require `monitoring.bukae.co.kr`.

Excluded:

- Gabia DNS
- public Nginx reverse proxy
- public Grafana HTTPS exposure
- `APP_MONITORING_GRAFANA_BASE_URL=https://monitoring.bukae.co.kr`

Included:

- API EC2 monitoring smoke checks
- GPU runtime/tunnel smoke checks
- Prometheus/Loki query client tests
- documentation for the repeatable operational loop

## Why This Comes Before Domain Exposure

The monitoring stack should be internally reliable before it is exposed through a domain.

The domain only changes browser access. It does not make metrics, logs, alerts, tunnels, or collectors more reliable.

## Phase 1: Client-Level Test Coverage

Add focused tests for:

- `PrometheusQueryClient`
- `LokiQueryClient`

Coverage:

- no base URL configured
- success vector response
- empty vector result
- non-success/error response

Acceptance:

- monitoring tests pass
- full API test suite still passes

## Phase 2: API EC2 Monitoring Smoke Script

Add:

```text
ops/monitoring/smoke-check.sh
```

Checks:

- API health endpoint
- Prometheus readiness
- Grafana health
- Loki readiness
- `/admin/monitoring` unauthenticated guard returns `401` or `403`
- Prometheus API target query succeeds
- Loki API log query succeeds

Acceptance:

- script exits `0` when monitoring stack is healthy
- script exits non-zero when core local endpoints are down

## Phase 3: GPU Runtime Smoke Script

Add:

```text
ops/monitoring/gpu/check-runtime.sh
```

Checks:

- worker log file exists
- Temporal server log file exists
- Alloy log file exists or warning
- local Loki tunnel endpoint `127.0.0.1:13100/ready`
- worker metrics endpoint `127.0.0.1:9808/metrics`
- tunnel-exposed local ports used by API EC2 scrape path where applicable

Acceptance:

- script can be copied to `/home/bukae/monitoring/check-runtime.sh`
- script identifies missing tunnel/exporter/log-file failures clearly

## Phase 4: Runtime Deployment

API EC2:

```bash
scp ops/monitoring/smoke-check.sh ubuntu@43.201.144.113:/home/ubuntu/monitoring/smoke-check.sh
ssh ubuntu@43.201.144.113 'chmod +x /home/ubuntu/monitoring/smoke-check.sh && /home/ubuntu/monitoring/smoke-check.sh'
```

GPU:

```bash
scp ops/monitoring/gpu/check-runtime.sh bukae-gpu:/home/bukae/monitoring/check-runtime.sh
ssh bukae-gpu 'chmod +x /home/bukae/monitoring/check-runtime.sh && /home/bukae/monitoring/check-runtime.sh'
```

## Phase 5: Documentation

Update:

```text
ops/monitoring/README.md
ops/monitoring/gpu/README.md
```

Document:

- when to run smoke checks
- expected success output
- what failures usually mean

## Completion Criteria

- [x] Prometheus/Loki query clients have focused unit tests.
- [x] API EC2 smoke script exists.
- [x] GPU runtime smoke script exists.
- [x] README documents both scripts.
- [x] Local monitoring-focused tests pass.
- [x] Full API test suite passes.
- [x] API EC2 smoke script runs successfully.
- [x] GPU runtime smoke script runs successfully or reports a concrete known blocker.

## Completion Notes

- Added focused `PrometheusQueryClient` and `LokiQueryClient` unit tests.
- Added `MonitoringLogAlertService` warning-path and cooldown regression tests.
- Added API EC2 smoke check and wired it into the API deploy health gate.
- Added GPU runtime check and fixed the GPU metrics startup path so `gpu-node`
  maps to real `node_exporter` metrics on `127.0.0.1:9100`.
- Reduced `BukaeApiHigh5xxRate` alert noise by requiring meaningful request volume.
- Verified on API EC2:
  - API health
  - Prometheus readiness
  - Grafana health
  - Loki readiness
  - unauthenticated `/admin/monitoring` guard
  - API, GPU, and worker Prometheus targets
  - Loki metric query
- Verified on GPU:
  - worker log
  - Temporal log
  - Alloy process
  - Loki push tunnel
  - worker metrics
  - node exporter
  - GPU exporter
