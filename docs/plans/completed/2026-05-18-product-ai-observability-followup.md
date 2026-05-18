# 2026-05-18 Product and AI Observability Follow-up Plan

## Status

- State: completed
- Owner: backend / infra / monitoring
- Source plan: `docs/plans/completed/2026-05-18-product-ai-observability-plan.md`
- Scope:
  - Nginx access/error log collection into Loki
  - Product Funnel dashboard
  - AI Cost and Quality dashboard
  - monitoring smoke-check expansion
  - operational runbooks
  - optional frontend explicit product events

## Current Verified State

Already completed:

- Spring stores `product_events`, `ai_observability_events`, and `audit_events`.
- Spring records server-side project lifecycle product events.
- Spring exposes an internal AI observability ingest endpoint.
- `bukae-ai` emits Gemini/LLM telemetry to Spring.
- Loki collects API Docker logs and monitoring container logs.
- GPU worker logs are collected through the GPU-side Alloy path.
- `Bukae Logs Overview` exists.
- `Bukae Operations Overview` includes API host disk, API container memory, and API container CPU panels.
- API EC2 monitoring smoke check passes.
- `monitoring.bukae.co.kr` is live behind HTTPS, Nginx Basic Auth, and Grafana login.

Verified gaps:

- `ops/monitoring/alloy/api.alloy` currently collects Docker logs only; it does not collect `/var/log/nginx/monitoring_access.log` or `/var/log/nginx/monitoring_error.log`.
- There is no separate `Product Funnel Overview` Grafana dashboard file yet.
- There is no separate `AI Cost and Quality Overview` Grafana dashboard file yet.
- `ops/monitoring/smoke-check.sh` does not yet validate product/AI dashboards, Nginx log labels, or dashboard JSON provisioning.
- There are no dedicated runbooks for high disk usage, worker down, LLM validation spike, benchmark source failures, or high API memory.
- Frontend explicit click/search/view events are intentionally not implemented yet.

## Non-goals

- Do not store raw request/response bodies by default.
- Do not store raw prompts or full LLM outputs in logs.
- Do not add an external SaaS analytics platform before the local event taxonomy is stable.
- Do not expose Prometheus, Loki, cAdvisor, node-exporter, or exporter ports publicly.

## Phase 1: Nginx Log Collection

Goal:

- Make external monitoring domain access visible in Loki without exposing sensitive request content.

Tasks:

- Extend API-side Alloy config with file sources for:
  - `/var/log/nginx/monitoring_access.log`
  - `/var/log/nginx/monitoring_error.log`
- Attach low-cardinality labels only:
  - `env="prod"`
  - `service="nginx"`
  - `host_role="api"`
  - `host="api-ec2"`
  - `source="file"`
  - `log_type="access"` or `log_type="error"`
- Do not label by IP, URI, user, project, trace id, or status code.
- Add logrotate check or document that Nginx logs are rotated by OS logrotate.
- Reload/restart Alloy after config update.

Acceptance:

- Loki query succeeds:

```logql
sum(count_over_time({service="nginx"}[5m]))
```

- Nginx access/error logs are searchable from Grafana.
- Public ports remain limited to `80`, `443`, and SSH.

## Phase 2: Product Funnel Dashboard

Goal:

- Make the core product funnel visible without direct raw DB browsing.

Recommended first implementation:

- Prefer Spring aggregate endpoints or Prometheus-exported counters over direct Grafana PostgreSQL access.
- Keep raw event rows in PostgreSQL for drilldown through backend/admin tooling later.

Minimum panels:

- Projects created per hour/day.
- Benchmark submitted/completed/failed counts.
- Intake submitted counts.
- Planning ready/failed counts.
- Brief approved counts.
- Generation started/completed/failed counts.
- Failure categories by stage.
- Category distribution.

Acceptance:

- A dashboard file exists under `ops/monitoring/grafana/dashboards/`.
- Dashboard uses stable aggregates, not raw sensitive payload fields.
- Admin can answer which stage users fail or drop at most often.

## Phase 3: AI Cost and Quality Dashboard

Goal:

- Make LLM cost, latency, model usage, and validation failures visible.

Minimum panels:

- LLM calls by prompt name.
- LLM calls by model name.
- Estimated cost by model/prompt.
- Input/output token totals.
- Cache hit ratio where available.
- Latency p50/p95 by prompt.
- Failure category counts.
- Structured output validation failure trend.
- Generation guide contract failure trend.

Acceptance:

- A dashboard file exists under `ops/monitoring/grafana/dashboards/`.
- Dashboard can identify expensive prompts and high-failure prompts.
- No panel requires raw prompt or raw LLM output storage.

## Phase 4: Smoke Check Expansion

Goal:

- Make monitoring regressions detectable after deploy.

Tasks:

- Validate dashboard JSON files exist:
  - operations overview
  - logs overview
  - product funnel overview
  - AI cost/quality overview
- Validate Grafana provisioning can see those dashboards.
- Validate Loki labels:
  - `api-server`
  - `bukae-ai-worker`
  - `monitoring`
  - `nginx` after Phase 1
- Validate Prometheus queries for:
  - API up
  - GPU host up
  - worker up
  - API disk usage
  - API container memory
- Keep failures actionable with exact query names.

Acceptance:

- `ops/monitoring/smoke-check.sh` fails when a dashboard or required query disappears.

## Phase 5: Runbooks

Create concise runbooks under `docs/runbooks/` or `ops/monitoring/runbooks/`:

- `high-api-disk-usage.md`
- `high-api-memory.md`
- `worker-down.md`
- `llm-validation-failure-spike.md`
- `benchmark-source-failure-spike.md`

Each runbook must include:

- Grafana dashboard link or panel name.
- First command to run.
- Most likely causes.
- Safe remediation.
- Escalation condition.
- Rollback/cleanup command when relevant.

Acceptance:

- Slack alert text can point to a matching runbook.

## Phase 6: Optional Frontend Product Events

Status:

- Deferred until the frontend is intentionally touched.

Recommended events:

- `page:view`
- `project:create_clicked`
- `benchmark:source_submitted`
- `intake:form_started`
- `intake:form_submitted`
- `planning:retry_clicked`
- `generation:retry_clicked`

Rules:

- Do not capture keystrokes.
- Do not capture full form bodies.
- Batch events where practical.
- Keep event schema allow-listed.

Acceptance:

- Frontend events complement server lifecycle events; they do not replace server truth.

## Completion Criteria

- [x] Nginx access/error logs are collected in Loki with safe labels.
- [x] Product Funnel dashboard exists and is provisioned.
- [x] AI Cost and Quality dashboard exists and is provisioned.
- [x] Smoke check validates required dashboards and key queries.
- [x] Runbooks exist for the first operational failure modes.
- [x] Raw secrets, cookies, tokens, full prompts, and full request/response bodies are not stored by default.

## Completion Notes

- Spring now exports DB-backed rolling-window product and AI observability aggregates as Prometheus metrics.
- AI metrics include prompt/model counts, failures, estimated cost, token totals, cache hit ratio, average latency, and p50/p95 latency.
- API-side Alloy now tails Nginx monitoring-domain access/error logs with low-cardinality labels only.
- Grafana dashboards added:
  - `Bukae Product Funnel Overview`
  - `Bukae AI Cost and Quality Overview`
- EC2 monitoring stack was updated:
  - `alloy-api` was recreated with the Nginx file source.
  - Grafana was restarted and dashboard provisioning confirmed through the Grafana API.
  - `/home/ubuntu/monitoring/smoke-check.sh` passed.
- Frontend explicit product events remain deferred by design.

## Verification

```bash
python3 scripts/check_agent_docs.py
cd api-server && ./gradlew --no-daemon compileJava
cd api-server && ./gradlew --no-daemon test --tests com.java.bukae.observability.service.ObservabilityMetricsPublisherTest
cd api-server && ./gradlew --no-daemon test --tests 'com.java.bukae.observability.*'
cd api-server && ./gradlew --no-daemon postgresTest --tests com.java.bukae.project.persistence.PostgresPersistenceSmokeTest
bash -n ops/monitoring/smoke-check.sh
node -e "for (const f of ['ops/monitoring/grafana/dashboards/bukae-overview.json','ops/monitoring/grafana/dashboards/bukae-logs.json','ops/monitoring/grafana/dashboards/bukae-product-funnel.json','ops/monitoring/grafana/dashboards/bukae-ai-quality.json']) { JSON.parse(require('fs').readFileSync(f, 'utf8')); console.log('valid', f); }"
git diff --check
ssh -o StrictHostKeyChecking=no -i /Users/sehyeon/bukae-API.pem ubuntu@43.201.144.113 'cd /home/ubuntu/monitoring && ./smoke-check.sh'
```
