# 2026-05-16 Centralized Log Observability

## Status

- State: Active
- Owner: backend / infra / GPU worker runtime
- Scope: API EC2, GPU server, Spring API logs, `bukae-ai` worker logs, Temporal logs, monitoring stack, Grafana log search, Slack alert rules.
- Primary goal: 팀원이 Bukae 관리자 모니터링 페이지와 Grafana에서 API 서버, GPU 서버, Temporal worker의 로그를 한 곳에서 검색하고 장애 원인을 빠르게 좁힐 수 있게 한다.
- Non-goal: ELK/OpenSearch 대규모 클러스터, 외부 유료 SaaS 필수 도입, 사용자용 로그 UI, 로그 기반 장기 데이터 웨어하우스.

## Problem

현재 운영 상태는 Prometheus/Grafana 기반 metric 관측으로 1차 개선되었다. 그러나 장애 분석에는 아직 다음 공백이 있다.

- API 서버와 GPU worker 로그를 한 화면에서 시간축으로 같이 볼 수 없다.
- `project_id`, `workflow_id`, `run_id`, `traceId`, `failure_category`로 장애 로그를 빠르게 검색할 수 없다.
- Slack 알림을 받은 뒤 관련 로그로 바로 이동하는 경로가 없다.
- GPU 서버에 SSH로 접속해서 `tail`해야 하므로 팀원이 장애를 재현하거나 공유하기 어렵다.
- Docker container 재시작, worker 재시작, 파일 rotate 이후에도 최근 로그를 안정적으로 조회할 중앙 저장소가 없다.
- 현재 Slack 알림은 "알림 채널"이지 검색 가능한 로그 저장소가 아니다.

이 계획은 metric dashboard의 다음 단계로, `logs -> Loki -> Grafana` 경로를 추가한다.

## Current State

### API Server

Spring API는 이미 운영 로그를 남길 기본기가 있다.

- `logback-spring.xml`
  - console log
  - prod file log: `./logs/application.log`
  - prod error log: `./logs/error.log`
  - async appender
  - `traceId`, `userEmail` MDC 포함
- `RequestMdcFilter`
  - `X-Request-ID`가 있으면 trace id로 사용
  - 없으면 8자리 UUID prefix 생성
- `AuthenticatedUserMdcFilter`
  - 인증된 요청이면 `userEmail`을 MDC에 넣음
- `GlobalExceptionHandler`
  - business exception, validation error, server error 로그와 Slack 알림 처리
- project runtime / workflow 코드
  - `project_id`, `planning_session_id`, `generation_request_id`, `failure_category` 등 장애 분석에 필요한 필드를 로그 메시지에 이미 포함하는 편이다.

### GPU Worker

`bukae-ai`도 로그 수집 대상이 명확하다.

- Worker log file:
  - `/home/bukae/bukae-ai/logs/bukae-ai-temporal.log`
- Temporal server log file:
  - `/home/bukae/temporal/logs/temporal.log`
- Log helper scripts:
  - `scripts/manage_temporal_worker.sh`
  - `scripts/manage_temporal_server.sh`
  - `scripts/tail_temporal_stack.sh`
- Python logger:
  - `src/utils/logging_config.py`
  - KST timestamp
  - logger name / level / message
  - stable key-value extras appended after `|`
- Existing important log fields:
  - `project_id`
  - `workflow_id`
  - `run_id`
  - `activity_name`
  - `failure_category`
  - `latencyTrace`
  - Gemini prompt/model/token/cost metadata

### Monitoring Stack

`ops/monitoring` currently contains Prometheus/Grafana metric stack.

- `docker-compose.yml`
  - Prometheus
  - Grafana
  - node-exporter
  - cAdvisor
- `prometheus/prometheus.yml`
  - API actuator metrics
  - API host/container metrics
  - GPU host/device/worker metrics through reverse tunnel
- `grafana/provisioning/datasources/prometheus.yml`
  - Prometheus datasource
- `grafana/dashboards/bukae-overview.json`
  - operations overview dashboard

There is no Loki/Alloy configuration yet.

## Industry Direction

### Adopt

Use the Grafana stack already introduced for metrics.

- Loki for centralized log storage and search.
- Grafana for log exploration and dashboards.
- Grafana Alloy for log collection and forwarding.

This fits the current architecture because:

- Prometheus/Grafana already run on API EC2.
- API EC2 is more stable than the GPU server and should own the observability control plane.
- GPU server can go down; when it does, logs already shipped to Loki remain queryable.
- Grafana can show metrics and logs together.

### Avoid

Do not introduce Promtail for a new deployment.

- Grafana documents Promtail as deprecated and in LTS/EOL window.
- New log collection should use Alloy unless there is a strong compatibility reason.

Do not introduce ELK/OpenSearch at this stage.

- It is operationally heavier.
- It introduces more JVM/service resource burden.
- It is not necessary for the current team size and traffic level.

Do not use high-cardinality labels in Loki.

- Loki labels are index labels, not arbitrary fields.
- `traceId`, `projectId`, `workflowId`, `userEmail`, and `requestId` must not be promoted to labels.
- These values should stay in the log body or structured metadata and be searched with LogQL parsing.

References:

- Grafana Alloy Docker log collection: https://grafana.com/docs/alloy/latest/monitor/monitor-docker-containers/
- Grafana Loki label best practices: https://grafana.com/docs/loki/latest/get-started/labels/bp-labels/
- Promtail deprecation/EOL notice: https://grafana.com/docs/loki/latest/send-data/promtail/
- OpenTelemetry log data model: https://opentelemetry.io/docs/specs/otel/logs/data-model/

## Target Architecture

```text
API EC2
  bukae-api-server
    stdout/stderr logs
    /app/logs/application.log
    /app/logs/error.log

  Docker
    container json logs

  Alloy API collector
    reads API Docker logs
    reads API file logs if mounted
    adds low-cardinality labels
    sends logs to Loki

  Loki
    stores searchable recent logs
    local persistent volume
    retention policy

  Grafana
    Prometheus datasource
    Loki datasource
    operations dashboard
    log exploration links
    alert panels

GPU Server
  bukae-ai worker
    /home/bukae/bukae-ai/logs/bukae-ai-temporal.log

  Temporal server
    /home/bukae/temporal/logs/temporal.log

  GPU metrics helper logs
    /home/bukae/monitoring/*.log

  Alloy GPU collector
    reads GPU file logs
    adds low-cardinality labels
    sends logs to API EC2 Loki through secure path
```

## Deployment Decision

### Loki Placement

Run Loki on API EC2 inside `ops/monitoring/docker-compose.yml`.

Reasons:

- API EC2 already hosts Prometheus/Grafana.
- Grafana can reach Loki over the private Docker network.
- Binding Loki to `127.0.0.1` avoids public exposure.
- GPU server instability should not delete already collected logs.

### API Collector Placement

Run API-side Alloy as a Docker container in the same compose stack.

Recommended collection paths:

- Docker logs via Docker socket:
  - source: `/var/run/docker.sock`
  - target: `bukae-api-server`, monitoring containers
- Optional file logs:
  - source: API container mounted log directory if available
  - target: `application.log`, `error.log`

Initial implementation should prefer Docker stdout/stderr logs because the API container already emits console logs and this avoids requiring a new host bind mount for `/app/logs`.

### GPU Collector Placement

Run GPU-side Alloy as a user-level process if Docker sudo is still unavailable on the GPU server.

Preferred future path:

- systemd user service:
  - `~/.config/systemd/user/bukae-alloy.service`
  - starts Alloy on boot
  - restarts on failure

Practical initial path:

- install/download Alloy binary under `/home/bukae/monitoring/bin/alloy`
- config at `/home/bukae/monitoring/alloy/config.alloy`
- startup script at `/home/bukae/monitoring/start-log-collector.sh`
- crontab `@reboot` fallback if systemd user is not available

This matches the current GPU reality where metrics exporter and reverse tunnels already use user-space scripts.

## Network and Security

### Binding

- Prometheus: keep `127.0.0.1:9090`
- Grafana: keep `127.0.0.1:3000`
- Loki: bind to `127.0.0.1:3100` on API EC2, or only Docker network if no host access is needed.
- API Alloy: inside Docker network, sends to `http://loki:3100/loki/api/v1/push`.
- GPU Alloy: must not push to public unauthenticated Loki endpoint.

### GPU to Loki Path Options

Option A: SSH reverse tunnel, recommended for current setup.

```text
GPU Alloy -> 127.0.0.1:13100
reverse SSH tunnel -> API EC2 127.0.0.1:3100
API EC2 Loki receives push
```

Pros:

- No public Loki port.
- Matches current reverse tunnel operating pattern.
- If GPU is down, log shipping stops but API/Grafana/Loki remain up.

Cons:

- Another tunnel process to supervise.
- API EC2 SSH key currently exists on GPU for monitoring tunnels; long-term this should be replaced by a restricted tunnel key.

Option B: private network allow-list.

```text
GPU Alloy -> API EC2 private IP:3100
security group allows only GPU private IP
```

Pros:

- Simpler runtime.
- No SSH tunnel dependency.

Cons:

- Requires private networking or carefully restricted firewall.
- Not always available if GPU server is outside the same cloud/VPC.

Initial plan: use Option A unless private networking is verified.

### Authentication

Initial Loki should not be publicly exposed, so network isolation is the first control.

If Loki must be exposed beyond localhost later:

- put it behind reverse proxy auth
- require mTLS or basic auth with strong secret
- avoid direct public internet access

### Sensitive Data

Logs must not contain:

- access token
- refresh token
- OAuth authorization code
- cookie value
- API keys
- Supabase service role key
- DB password
- raw request body with secrets

Required guardrails:

- Keep Spring request logging headers disabled.
- Keep request body logging DEBUG-only and capped.
- Audit Slack alert payload inclusion setting.
- Add log review for auth/refresh endpoints before enabling central collection broadly.
- Prefer logging IDs and summaries over full payloads.

## Loki Label Model

Use only low-cardinality labels.

Required labels:

```text
env="prod"
service="api-server" | "bukae-ai-worker" | "temporal-server" | "monitoring"
host_role="api" | "gpu"
host="api-ec2" | "aigpu66"
source="docker" | "file"
log_type="application" | "error" | "worker" | "temporal" | "metrics-helper"
```

Optional low-cardinality labels:

```text
level="INFO" | "WARN" | "ERROR"
container="bukae-api-server" | "bukae-prometheus" | "bukae-grafana"
```

Forbidden labels:

```text
traceId
projectId
project_id
workflow_id
run_id
activity_id
userEmail
email
path
request_uri
benchmarkSubmissionId
planningSessionId
generationRequestId
```

Reason:

- These fields have high cardinality.
- Promoting them to labels can explode Loki index size and query cost.
- They should remain searchable in log lines.

## Log Format Plan

### Phase 1: Collect Existing Text Logs

Do not block centralization on full JSON logging.

Collect current logs as text first:

- Spring pattern logs are regular and include `[traceId] [userEmail]`.
- Python logs append stable key-value extras after `|`.
- Temporal logs include workflow/activity metadata.

This gives immediate operational value with minimal code risk.

### Phase 2: Normalize Important Fields

After log collection is stable, improve parseability:

- Spring:
  - consider JSON encoder or logstash encoder only if needed
  - keep console readability for `docker logs`
  - keep `traceId`, `userEmail`
  - add `projectId` to MDC for project endpoints if feasible
- Python:
  - add optional JSON formatter mode: `LOG_FORMAT=json`
  - keep text formatter as default for SSH tail readability if desired
  - ensure `project_id`, `workflow_id`, `run_id`, `activity_name`, `failure_category` are emitted as structured extras whenever available

Decision:

- Phase 1 should not change application log format.
- Phase 2 may introduce JSON logging behind env flags.

## Sources to Collect

### API EC2

Required:

- `bukae-api-server` Docker stdout/stderr
- `bukae-prometheus` Docker stdout/stderr
- `bukae-grafana` Docker stdout/stderr
- `bukae-cadvisor` Docker stdout/stderr
- `bukae-node-exporter` Docker stdout/stderr
- `/home/ubuntu/monitoring/*.log`

Optional if mounted:

- API file logs:
  - `/app/logs/application.log`
  - `/app/logs/error.log`

### GPU Server

Required:

- `/home/bukae/bukae-ai/logs/bukae-ai-temporal.log`
- `/home/bukae/temporal/logs/temporal.log`
- `/home/bukae/monitoring/*.log`

Optional:

- shell startup logs for worker/tunnel scripts if separated later
- GPU exporter logs if moved to a dedicated file

## Grafana UX

### Datasource

Add Loki datasource provisioning:

```text
ops/monitoring/grafana/provisioning/datasources/loki.yml
```

Grafana should have:

- Prometheus datasource
- Loki datasource

### Dashboard Additions

Create or extend a dashboard with log panels.

Recommended first panels:

- Recent API ERROR logs
  - `{service="api-server", level="ERROR"}`
- Recent API WARN logs
  - `{service="api-server"} |= "WARN"`
- Recent worker failures
  - `{service="bukae-ai-worker"} |= "failed" or |= "실패"`
- Recent `planning_pt1_failed`
  - `{service="bukae-ai-worker"} |= "planning_pt1_failed"`
- Recent slow Gemini calls
  - `{service="bukae-ai-worker"} |= "느린 Gemini 호출"`
- Temporal workflow failures
  - `{service="temporal-server"} |= "failed" or |= "Failure"`
- Monitoring tunnel/exporter logs
  - `{service="monitoring", host_role="gpu"}`

### Admin Page Linkage

The Spring admin monitoring page should not reimplement full log search.

Recommended:

- keep `/admin/monitoring` as health summary
- add Grafana deep links later:
  - API logs
  - GPU worker logs
  - Temporal logs
  - planning failures
  - Gemini slow calls

Because Grafana itself has login, query UI, time range, and log viewer, the Bukae page should be a curated entry point, not a duplicate log explorer.

## Alert Plan

### Keep Slack Notification Policy Simple

Metrics alerts should remain Prometheus/Grafana based.

Log alerts should be added only for high-signal events.

Initial log alert candidates:

- API `ERROR` count over threshold for 5 minutes.
- `planning_pt1_failed` count over threshold for 10 minutes.
- `SlotReadinessEvaluationError` repeated.
- `FastPt1QuestionGenerationError` repeated.
- `GeminiClient` slow call over threshold repeated.
- worker process start/exit loop detected.
- Temporal server startup failure.
- OAuth or refresh invalid token surge only if it is not expected user behavior.

Avoid alerting on:

- normal 401 bot scans such as `/RDWeb/Pages/`
- single validation error
- one-off model repair retry
- normal refresh token rotation failure caused by stale browser state

### Alert Output

Slack alert should include:

- service
- severity
- short summary
- time window
- count
- Grafana Explore link
- suggested first query

Do not include:

- request payload
- token/cookie/header
- raw user content beyond short sanitized summary

## Retention and Storage

Initial retention:

- Loki retention: 14 days or 30 days
- Prometheus retention remains as currently configured

Reason:

- Current need is incident debugging, not compliance archive.
- API EC2 disk should stay predictable.

Storage guardrails:

- persistent Docker volume for Loki
- compactor/retention enabled if using Loki single binary
- disk usage alert on API EC2
- avoid high-cardinality labels
- avoid collecting huge binary/temp files

Future:

- If logs become business-critical, move Loki object storage to S3-compatible storage.
- If compliance retention is needed, introduce a separate archival pipeline.

## Implementation Plan

### Phase 0: Baseline Verification

Checklist:

- [x] Confirm current API EC2 monitoring stack path: `/home/ubuntu/monitoring`.
- [x] Confirm current Grafana and Prometheus containers are healthy.
- [x] Confirm GPU reverse tunnels and forwarders are healthy.
- [x] Confirm API logs are visible via `docker logs bukae-api-server`.
- [x] Confirm API file logs exist inside the container or decide to rely on stdout only.
- [x] Confirm GPU worker log paths exist:
  - `/home/bukae/bukae-ai/logs/bukae-ai-temporal.log`
  - `/home/bukae/temporal/logs/temporal.log`
- [x] Confirm whether GPU can run Docker without sudo. If not, use user-space Alloy.

Validation commands:

```bash
docker ps --format 'table {{.Names}}\t{{.Status}}\t{{.Ports}}'
curl -fsS http://127.0.0.1:9090/-/ready
curl -fsS http://127.0.0.1:3000/api/health
docker logs --tail 50 bukae-api-server
```

GPU:

```bash
test -f /home/bukae/bukae-ai/logs/bukae-ai-temporal.log
test -f /home/bukae/temporal/logs/temporal.log
tail -n 20 /home/bukae/bukae-ai/logs/bukae-ai-temporal.log
```

### Phase 1: Add Loki to API Monitoring Stack

Files:

- `ops/monitoring/docker-compose.yml`
- `ops/monitoring/loki/loki.yml`
- `ops/monitoring/README.md`

Tasks:

- [x] Add `loki` service.
- [x] Bind Loki to localhost only if host port is exposed.
- [x] Add persistent `loki-data` volume.
- [x] Configure local filesystem storage.
- [x] Configure retention.
- [x] Set sane ingestion limits for a small deployment.
- [x] Document startup and health check commands.

Health checks:

```bash
curl -fsS http://127.0.0.1:3100/ready
curl -fsS http://127.0.0.1:3100/loki/api/v1/labels
```

Acceptance:

- Loki starts with compose.
- Loki data survives container restart.
- Loki is not publicly exposed.

### Phase 2: Add Grafana Loki Datasource

Files:

- `ops/monitoring/grafana/provisioning/datasources/loki.yml`
- optionally update `ops/monitoring/grafana/dashboards/bukae-overview.json`

Tasks:

- [x] Provision Loki datasource.
- [x] Keep Prometheus datasource untouched.
- [x] Add at least one log panel or document Explore queries.

Acceptance:

- Grafana datasource API shows Loki.
- Grafana Explore can query `{service=~".+"}` after test logs are ingested.

### Phase 3: Add API-Side Alloy Collector

Files:

- `ops/monitoring/docker-compose.yml`
- `ops/monitoring/alloy/api.alloy`
- `ops/monitoring/README.md`

Tasks:

- [x] Add `alloy-api` service.
- [x] Mount Docker socket read-only.
- [x] Collect only relevant container logs first.
- [x] Apply relabeling:
  - container name -> `container`
  - service mapping:
    - `bukae-api-server` -> `api-server`
    - `bukae-prometheus`, `bukae-grafana`, `bukae-cadvisor`, `bukae-node-exporter` -> `monitoring`
  - `env=prod`
  - `host_role=api`
  - `host=api-ec2`
  - `source=docker`
- [x] Drop noisy or irrelevant containers if needed.
- [x] Send to `http://loki:3100/loki/api/v1/push`.

Security:

- Docker socket is sensitive. Mount read-only and only inside the monitoring host.
- Do not expose Alloy HTTP endpoints publicly.

Acceptance:

- Query returns API logs:

```logql
{service="api-server"}
```

- Query returns monitoring container logs:

```logql
{service="monitoring", host_role="api"}
```

### Phase 4: Add GPU-Side Alloy Collector

Repository files:

- `ops/monitoring/gpu/alloy-gpu.alloy`
- `ops/monitoring/gpu/start-log-collector.sh`
- `ops/monitoring/gpu/README.md`

Runtime paths on GPU:

- `/home/bukae/monitoring/alloy/config.alloy`
- `/home/bukae/monitoring/bin/alloy`
- `/home/bukae/monitoring/start-log-collector.sh`
- `/home/bukae/monitoring/logs/alloy.log`

Tasks:

- [x] Create GPU Alloy config for file tailing.
- [x] Tail worker log:
  - label `service="bukae-ai-worker"`
  - label `log_type="worker"`
- [x] Tail Temporal server log:
  - label `service="temporal-server"`
  - label `log_type="temporal"`
- [x] Tail monitoring helper logs:
  - label `service="monitoring"`
  - label `log_type="metrics-helper"`
- [x] Add labels:
  - `env="prod"`
  - `host_role="gpu"`
  - `host="aigpu66"`
  - `source="file"`
- [x] Send logs to local tunnel endpoint.
- [x] Add startup script.
- [x] Add crontab or systemd user startup.

Acceptance:

Queries:

```logql
{service="bukae-ai-worker", host_role="gpu"}
{service="temporal-server", host_role="gpu"}
```

must return fresh logs.

### Phase 5: Secure GPU Log Shipping

Tasks:

- [x] Reuse or extend current GPU reverse SSH tunnel startup.
- [x] Add Loki push tunnel:
  - GPU local `127.0.0.1:13100`
  - API EC2 `127.0.0.1:3100`
- [x] Prefer a dedicated restricted SSH key later.
- [x] Ensure tunnel auto-starts after GPU reboot.
- [x] Ensure tunnel failure is visible through logs and metrics.

Validation:

```bash
curl -fsS http://127.0.0.1:13100/ready
```

from GPU should return Loki readiness through the tunnel.

### Phase 6: Dashboard and Explore Links

Tasks:

- [x] Add Grafana dashboard panels for recent errors.
- [x] Add dashboard variables:
  - service
  - host_role
  - log_type
- [x] Add Prometheus-to-Loki correlation notes in README.
- [x] Add optional deep links from `/admin/monitoring` cards to Grafana Explore.

Acceptance:

- Team member can open Grafana and filter:
  - API error logs
  - worker failure logs
  - Temporal logs
  - Gemini slow call logs
  - `planning_pt1_failed`

### Phase 7: Log Alert Rules

Tasks:

- [x] Decide alert engine:
  - Spring-managed Loki metric queries using the existing Slack webhook.
  - Grafana-managed alerting remains a later migration option.
- [x] Add first high-signal alerts:
  - API ERROR surge
  - worker repeated failure
  - planning PT1 repeated failure
  - Gemini slow call repeated
  - Temporal server error surge
- [x] Configure Slack delivery through existing `SlackWebhookService`.
- [x] Include Grafana Explore link in notification.

Acceptance:

- Test alert can be fired and resolved.
- No alert fires for normal bot 401 scans.

### Phase 8: Optional Structured Logging Hardening

This is not required for first rollout.

Spring:

- [x] Defer JSON log encoder until text-based Loki alerts prove too noisy.
- [x] Defer optional env-driven JSON log mode.
- [x] Defer `projectId` MDC enrichment until a concrete search/alert need appears.
- [x] Keep token/cookie/header sanitization.

Python:

- [x] Defer `LOG_FORMAT=json` option.
- [x] Defer structured extras.
- [x] Ensure ANSI color is disabled for file logs collected by Alloy.

Acceptance:

- Existing `docker logs` remains readable.
- Loki queries become easier without high-cardinality labels.

## Concrete File Changes

Expected backend repository changes:

```text
ops/monitoring/docker-compose.yml
ops/monitoring/loki/loki.yml
ops/monitoring/alloy/api.alloy
ops/monitoring/grafana/provisioning/datasources/loki.yml
ops/monitoring/grafana/dashboards/bukae-overview.json
ops/monitoring/gpu/alloy-gpu.alloy
ops/monitoring/gpu/start-log-collector.sh
ops/monitoring/gpu/README.md
ops/monitoring/README.md
docs/plans/active/2026-05-16-centralized-log-observability.md
```

Possible API code changes, only if needed:

```text
api-server/src/main/resources/logback-spring.xml
api-server/src/main/java/com/java/bukae/security/filter/RequestMdcFilter.java
api-server/src/main/java/com/java/bukae/project/... optional project MDC helper
```

Possible `bukae-ai` repository changes, only if implementing Phase 8:

```text
src/utils/logging_config.py
scripts/manage_temporal_worker.sh
scripts/manage_temporal_server.sh
scripts/temporal-runtime-guide.md
```

## Validation Plan

### Local / Static

```bash
docker compose -f ops/monitoring/docker-compose.yml config
```

### API EC2

```bash
cd /home/ubuntu/monitoring
docker compose pull
docker compose up -d
docker compose ps
curl -fsS http://127.0.0.1:3100/ready
curl -fsS http://127.0.0.1:3000/api/health
```

### Loki Query API

```bash
curl -G 'http://127.0.0.1:3100/loki/api/v1/query' \
  --data-urlencode 'query={service="api-server"}'
```

### Grafana

- Confirm Loki datasource.
- Confirm Explore query works.
- Confirm dashboard log panels show recent entries.

### GPU

```bash
/home/bukae/monitoring/start-log-collector.sh
tail -n 50 /home/bukae/monitoring/logs/alloy.log
curl -fsS http://127.0.0.1:13100/ready
```

### End-to-End

Generate a harmless API request:

```bash
curl -i http://127.0.0.1:8080/actuator/health
```

Then query:

```logql
{service="api-server"} |= "actuator"
```

Generate or wait for worker heartbeat/log:

```logql
{service="bukae-ai-worker"} |= "Temporal worker"
```

## Rollback Plan

Rollback must not affect API serving.

Steps:

```bash
cd /home/ubuntu/monitoring
docker compose stop alloy-api loki
docker compose rm -f alloy-api loki
```

If Grafana provisioning causes issues:

```bash
docker compose restart grafana
```

GPU rollback:

```bash
pkill -f '/home/bukae/monitoring/bin/alloy' || true
crontab -l | grep -v 'bukae-gpu-log-collector' | crontab -
```

Data rollback:

- Do not delete `loki-data` unless disk pressure requires it.
- If disk pressure occurs, stop Loki and remove the Loki volume after confirming no production dependency exists.

## Risks and Mitigations

### Risk: Docker Socket Exposure

Alloy reading Docker logs may need Docker socket access.

Mitigation:

- mount socket read-only
- run only on API EC2
- do not expose Alloy
- keep config minimal

### Risk: Loki Disk Growth

Logs can grow faster than expected.

Mitigation:

- set retention
- set Loki limits
- add API EC2 disk alert
- avoid high-cardinality labels
- collect only relevant files/containers first

### Risk: GPU Tunnel Fragility

GPU server can reboot or tunnel can die.

Mitigation:

- `@reboot` or systemd user service
- monitor tunnel logs
- alert when GPU logs disappear for a long period if worker is expected to be up

### Risk: Sensitive Log Leakage

Centralizing logs increases blast radius if secrets are logged.

Mitigation:

- keep Loki localhost/private
- do not collect request headers
- audit auth/payment/storage logs
- sanitize Slack/log payloads
- avoid storing `.env` contents in logs

### Risk: Alert Noise

Log alerts can become noisy quickly.

Mitigation:

- start with dashboards and manual queries
- add only high-signal alerts
- use time windows and thresholds
- exclude known bot-scan noise

## Success Criteria

This plan is complete when:

- [x] Repository has Loki compose/config and persistent volume wiring.
- [x] Repository has Grafana Loki datasource provisioning.
- [x] Repository has API-side Alloy Docker log collector config.
- [x] Repository has GPU-side Alloy file log collector config/start script.
- [x] Repository has first Grafana log overview dashboard panels.
- [x] Loki runs on API EC2 and persists data.
- [x] API container logs are queryable in Loki/Grafana.
- [x] GPU worker and Temporal logs are queryable in Loki/Grafana.
- [x] Team can filter logs by `service`, `host_role`, and `log_type`.
- [x] Team can search by `traceId`, `project_id`, `workflow_id`, and `failure_category` in log body.
- [x] At least one high-signal log alert is tested or explicitly deferred.
- [x] README includes start/check commands.
- [x] No public unauthenticated Loki endpoint exists.

## Runtime Deployment Notes

Applied on 2026-05-16:

- API EC2 `/home/ubuntu/monitoring` now runs:
  - `bukae-loki`
  - `bukae-alloy-api`
  - existing `bukae-prometheus`
  - existing `bukae-grafana`
  - existing host/container exporters
- API EC2 Loki readiness verified:
  - `http://127.0.0.1:3100/ready`
- API Docker log ingestion verified with:
  - `{service="api-server"}`
- GPU server now has:
  - `/home/bukae/monitoring/bin/alloy`
  - `/home/bukae/monitoring/alloy/config.alloy`
  - `/home/bukae/monitoring/start-log-collector.sh`
  - crontab `@reboot /home/bukae/monitoring/start-log-collector.sh # bukae-gpu-log-collector`
- GPU tunnel updated:
  - metrics reverse tunnels preserved
  - local Loki push tunnel added: `127.0.0.1:13100 -> API EC2 127.0.0.1:3100`
- GPU log ingestion verified with smoke lines:
  - `{service="bukae-ai-worker"} |= "observability-smoke"`
  - `{service="temporal-server"} |= "observability-smoke"`

Remaining:

- Post-deploy smoke completed:
  - deployed image tag: `92ea23afc62e6a1a49e5a0e1550ff8545e8dc69c`
  - API container health: healthy
  - `/admin/monitoring` unauthenticated access: `401`
  - `APP_MONITORING_LOKI_BASE_URL=http://127.0.0.1:3100`
  - `APP_MONITORING_LOG_ALERT_ENABLED=true`
  - Loki alert query API returned `success`

## Recommended Execution Order

1. Add Loki and Grafana datasource locally in `ops/monitoring`.
2. Add API-side Alloy Docker collector.
3. Validate API logs in Grafana.
4. Prepare GPU Alloy config/scripts in repo.
5. Copy GPU scripts to server and start collector.
6. Validate GPU logs in Grafana.
7. Add dashboard panels and Explore links.
8. Add Spring-managed high-signal Loki alert rules with Slack delivery.
9. Run post-deploy smoke and close this document to completed.
