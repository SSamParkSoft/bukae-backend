# 2026-05-18 Product and AI Observability Plan

## Status

- State: completed for backend, AI worker, and monitoring dashboard foundation
- Owner: backend / AI worker / infra / product analytics
- Scope: Spring API, `bukae-ai` Temporal worker, project lifecycle events, LLM call telemetry, product usage events, Loki log overview, Grafana dashboards, privacy-safe payload handling.
- Primary goal: 운영자는 장애뿐 아니라 사용자가 어떤 플로우에서 무엇을 시도했고, 어떤 AI 호출이 어떤 비용/품질/실패를 만들었는지 한 화면에서 추적할 수 있어야 한다.
- Implementation note:
  - 완료: Spring `product_events`, `ai_observability_events`, `audit_events` persistence model, server-side product lifecycle event recording, internal AI observability ingest endpoint, `bukae-ai` Gemini telemetry sink, Loki logs overview dashboard redesign, API disk/container resource panels.
  - 보류: frontend explicit click/search/view event emission. 현재 요청 범위에서는 frontend 수정 없이 server-side lifecycle event와 worker telemetry까지만 적용했다.
  - 보류: raw request/response JSON 저장. 개인정보/프롬프트/응답 원문 저장 리스크 때문에 event summary 중심으로만 구현했다.
  - 후속: product/AI 전용 Grafana dashboard, Nginx log collection, smoke-check 확장, runbook 작성은 `2026-05-18-product-ai-observability-followup.md`에서 별도 추적한다.
- Non-goal:
  - 모든 request/response body 원문 저장.
  - 외부 SaaS 필수 도입.
  - 사용자 개인정보/토큰/쿠키/프롬프트 전문을 로그에 무분별하게 남기는 방식.
  - 장기 데이터 웨어하우스나 대규모 ELK/OpenSearch 클러스터 도입.

## Executive Summary

현재 Bukae는 metric 관측과 로그 검색의 1차 기반을 갖췄다.

- Prometheus/Grafana로 API, GPU, worker 상태를 볼 수 있다.
- Loki/Alloy로 API Docker log, monitoring container log, GPU worker log 일부를 모으고 있다.
- Spring `project_events`로 프로젝트 단계별 도메인 이벤트를 일부 남기고 있다.
- `bukae-ai`는 Gemini token/cost/latency를 로그로 남기고 Prometheus activity metric도 노출한다.

하지만 아직 다음 질문에는 답하기 어렵다.

- 유저가 어느 단계에서 많이 이탈하는가?
- 어떤 benchmark URL/source type이 많이 실패하는가?
- 어떤 prompt/model이 비용을 많이 쓰고 validation 실패를 많이 만드는가?
- PT1/PT2/generation 중 어떤 단계가 실제 병목인가?
- 사용자가 어떤 입력을 보냈고 어떤 종류의 JSON 결과를 받았는가?
- 특정 사용자/프로젝트의 문제를 trace id, project id, workflow id 기준으로 재현할 수 있는가?
- API host memory가 68%일 때 누가 메모리를 쓰는가?
- 로그 overview에서 장애 요약과 원문 로그를 동시에 볼 수 있는가?

이 계획은 로그, 제품 이벤트, AI telemetry를 분리한다.

```text
Operational Logs
  장애 분석용. Loki/Grafana 중심. 원문 payload 저장 금지.

Audit Events
  보안/관리자/권한 추적. DB 중심. append-only 성격.

Product Analytics Events
  사용자 행동/퍼널/기능 사용 분석. DB 중심, 추후 PostHog 호환 가능.

AI Observability Events
  LLM 호출, token, cost, latency, validation, artifact lineage. DB + metric + 제한적 artifact 중심.
```

핵심 원칙은 다음과 같다.

- 운영 로그에는 raw request/response body를 넣지 않는다.
- Loki label에는 `user_id`, `project_id`, `trace_id`, `workflow_id`를 넣지 않는다.
- 제품/AI 이벤트는 구조화된 DB row로 저장한다.
- 원문 JSON 저장은 기본 비활성화하고, 필요한 경우 redaction + 짧은 retention + 접근 제한을 둔다.
- Grafana는 집계와 drilldown 중심으로 구성한다.
- 나중에 PostHog/Amplitude 같은 제품 분석 도구를 붙여도 event taxonomy가 흔들리지 않게 한다.

## External References Reviewed

이번 계획은 다음 기준을 반영한다.

- Grafana Loki label best practices
  - Loki label은 source를 설명하는 낮은 cardinality 값에 적합하다.
  - trace id, order id, user id 같은 무한/고카디널리티 값을 label로 올리면 index와 stream 수가 커져 성능이 나빠진다.
  - Reference: https://grafana.com/docs/loki/latest/get-started/labels/bp-labels/
- Grafana Loki labels guide
  - label은 log stream index이며, 고카디널리티 값은 structured metadata 또는 log body로 다루는 것이 맞다.
  - Reference: https://grafana.com/docs/loki/latest/get-started/labels/
- OpenTelemetry GenAI semantic conventions
  - GenAI 호출은 model, operation, token usage 등으로 관측한다.
  - prompt/input/output content는 기본 수집하지 않고 opt-in으로 둬야 한다.
  - Reference: https://opentelemetry.io/docs/specs/semconv/gen-ai/gen-ai-spans/
- OWASP Logging Cheat Sheet
  - 로그 데이터는 sanitization이 필요하고, CR/LF 같은 log injection 방지와 민감정보 제거가 필요하다.
  - Reference: https://cheatsheetseries.owasp.org/cheatsheets/Logging_Cheat_Sheet.html
- PostHog product analytics direction
  - 제품 분석은 사용자 행동, funnel, retention, paths 등으로 제품 개선을 지원한다.
  - 사용자 데이터는 명확한 이벤트와 속성 체계로 다뤄야 하며, 운영 로그와 섞지 않는 것이 좋다.
  - Reference: https://posthog.com/

## Current State Assessment

### Metrics Overview

현재 `Bukae Operations Overview`는 다음 값을 보여준다.

- API Up
- GPU Host Up
- AI Worker Up
- API p95 latency
- GPU VRAM
- GPU temperature
- API request rate
- GPU utilization
- AI worker activity
- API host CPU/memory
- API process CPU
- API JVM heap/used/committed
- API host resources
- API JVM memory trend
- API process CPU trend

평가:

- 생존 여부와 리소스 상태 확인에는 충분하다.
- API JVM은 약 288MiB used, 404MiB committed 수준으로 안정적이다.
- API host memory 68%는 API JVM 때문이라기보다 OS cache, Docker, Prometheus, Loki, Grafana, Alloy 등의 합산일 가능성이 높다.
- 아직 컨테이너별 memory panel, disk usage, DB pool, GC pause, 4xx/5xx stat이 부족하다.

### Logs Overview

현재 `Bukae Logs Overview` 패널:

- `Recent API Errors`
  - `{service="api-server"} |= "ERROR"`
- `Recent Worker Failures`
  - `{service="bukae-ai-worker"} |= "실패"`
- `Temporal Server Logs`
  - `{service="temporal-server"}`
- `Gemini Calls`
  - `{service="bukae-ai-worker"} |= "GeminiClient"`
- `Planning PT1 Failures`
  - `{service="bukae-ai-worker"} |= "planning_pt1_failed"`

현재 Loki label values:

- `service=api-server`
- `service=bukae-ai-worker`
- `service=monitoring`

평가:

- 원문 로그 검색 시작점은 있다.
- 하지만 로그 overview가 모두 logs panel이라, “요약 수치 -> 추세 -> 원문” 흐름이 없다.
- `{service="temporal-server"}`는 현재 label values에 없으므로 해당 패널은 빈 값일 가능성이 높다.
- 최근 1시간 기준 monitoring 로그량이 많고, monitoring 쪽 ERROR count가 높게 잡혔다. monitoring stack 자체 noise를 분리해야 한다.
- Nginx access/error log 수집이 없다. 외부 요청, 봇, 401/403/404/5xx, monitoring subdomain 접근 문제를 추적하려면 필요하다.
- API request/response body는 로그에 넣지 않는 것이 맞지만, route/status/latency/user/project/trace 기준 이벤트는 별도 구조화 저장이 필요하다.

### Project Events

현재 `ProjectEvent`:

- table: `project_events`
- columns:
  - `project_event_id`
  - `project_id`
  - `event_type`
  - `event_summary`
  - `payload` jsonb
  - `created_at`
- indexes:
  - `project_id, created_at`
  - `event_type`

현재 `ProjectEventType`:

- `PROJECT_CREATED`
- `BENCHMARK_SUBMITTED`
- `BENCHMARK_ANALYSIS_COMPLETED`
- `BENCHMARK_ANALYSIS_FAILED`
- `CATEGORY_SELECTED`
- `INTAKE_SUBMITTED`
- `PLANNING_OPTIONS_READY`
- `PLANNING_FAILED`
- `BRIEF_REVISION_REQUESTED`
- `BRIEF_APPROVED`
- `GENERATION_STARTED`
- `GENERATION_FAILED`
- `GENERATION_COMPLETED`
- `PROJECT_CANCELLED`
- `PROJECT_FAILED`

평가:

- 프로젝트 timeline에는 적합하다.
- 제품 analytics/event lake로 쓰기에는 부족하다.
- `user_id`, `session_id`, `trace_id`, `workflow_id`, `event_source`, `event_version`, `privacy_classification`, `redaction_status`가 없다.
- event_type이 프로젝트 lifecycle에 묶여 있어 frontend click, route view, LLM call, validation failure, prompt cost 같은 이벤트를 넣기 어색하다.

## Target Architecture

```text
Frontend
  explicit product events
  route/page/step events
  user action events
  no raw form body unless approved

Spring API
  request metrics
  structured domain events
  audit events
  admin monitoring summary
  event ingestion endpoint for frontend/worker
  redaction and event schema validation

PostgreSQL / Supabase
  project_events: existing project timeline
  product_events: user/product behavior events
  ai_observability_events: LLM call and validation events
  audit_events: security/admin-sensitive events

bukae-ai Worker
  LLM call telemetry
  prompt/model/token/cost/latency events
  stage validation/failure events
  artifact lineage events

Prometheus
  aggregate counters/histograms from API and worker
  operational alerting

Loki
  sanitized operational logs
  no high-cardinality labels
  no raw sensitive payload

Grafana
  Operations Overview
  Logs Overview
  Product Funnel Overview
  AI Cost and Quality Overview
  Project Drilldown links
```

## Data Plane Separation

### 1. Operational Logs

Purpose:

- 장애 분석
- stack trace 확인
- trace id 기준 원문 로그 drilldown
- API/GPU/worker/monitoring 로그 검색

Storage:

- Loki

Allowed fields in log body:

- timestamp
- level
- service
- logger
- trace_id
- user_id hash or internal uuid only when needed
- project_id
- workflow_id
- activity_name
- failure_category
- route template
- status
- latency_ms
- exception_type
- short message

Disallowed:

- Authorization header
- Cookie
- refresh token
- access token
- Google API key
- Supabase key
- raw request body
- raw response body
- raw prompt
- raw LLM output
- full user free-text input
- email in general logs, unless already allowed by existing MDC and reviewed

Loki labels:

- `env`
- `service`
- `host_role`
- `host`
- `source`
- `log_type`
- `container`

Do not label:

- `user_id`
- `project_id`
- `trace_id`
- `workflow_id`
- `request_id`
- `email`
- `ip_address`
- `url`

### 2. Product Analytics Events

Purpose:

- 사용자 퍼널 분석
- 기능 사용량 분석
- 단계별 이탈/실패 분석
- 어떤 category/source/prompt가 많이 쓰이는지 분석

Storage:

- PostgreSQL table: `product_events`
- Future-compatible with PostHog/Amplitude export.

Characteristics:

- append-only
- normalized event name
- schema version
- privacy classification
- small bounded properties
- raw payload 금지

### 3. AI Observability Events

Purpose:

- LLM 비용/latency 추적
- prompt/model 품질 비교
- validation failure 추적
- artifact 생성 lineage 추적
- 재현 가능한 AI 장애 분석

Storage:

- PostgreSQL table: `ai_observability_events`
- Large artifact reference only if needed:
  - Supabase storage key
  - checksum
  - short retention

Characteristics:

- prompt/output 전문 저장 금지 기본값
- prompt name/version/model/route/token/cost/latency는 저장
- validation status와 failure reason 저장
- project/workflow/generation_request와 연결

### 4. Audit Events

Purpose:

- 보안 추적
- 관리자 행위 추적
- 로그인/로그아웃/refresh/admin monitoring access 확인

Storage:

- PostgreSQL table: `audit_events`

Examples:

- `auth:login_success`
- `auth:login_failure`
- `auth:refresh_reuse_detected`
- `auth:logout`
- `admin:monitoring_view`
- `admin:grafana_link_open`
- `security:csrf_origin_rejected`

Characteristics:

- 더 긴 retention 가능
- 변경/삭제 제한
- payload 최소화

## Proposed Database Model

### product_events

```sql
create table product_events (
    product_event_id uuid primary key,
    event_name varchar(120) not null,
    event_version integer not null,
    occurred_at timestamp not null,
    received_at timestamp not null,
    user_id uuid,
    project_id uuid,
    session_id varchar(120),
    trace_id varchar(64),
    source varchar(40) not null,
    route_template varchar(200),
    page_path varchar(300),
    workflow_step varchar(80),
    category varchar(80),
    properties jsonb not null,
    privacy_classification varchar(40) not null,
    redaction_status varchar(40) not null
);

create index idx_product_events_occurred_at on product_events (occurred_at);
create index idx_product_events_user_time on product_events (user_id, occurred_at desc);
create index idx_product_events_project_time on product_events (project_id, occurred_at desc);
create index idx_product_events_event_name_time on product_events (event_name, occurred_at desc);
create index idx_product_events_step_time on product_events (workflow_step, occurred_at desc);
```

Notes:

- `properties`에는 작은 값만 넣는다.
- 검색이 잦은 값은 column으로 승격한다.
- raw input/output 저장 금지.

### ai_observability_events

```sql
create table ai_observability_events (
    ai_event_id uuid primary key,
    event_name varchar(120) not null,
    event_version integer not null,
    occurred_at timestamp not null,
    received_at timestamp not null,
    project_id uuid,
    user_id uuid,
    workflow_id varchar(160),
    workflow_run_id varchar(160),
    activity_name varchar(120),
    activity_attempt integer,
    stage varchar(80),
    prompt_name varchar(160),
    prompt_version varchar(100),
    model_name varchar(120),
    model_route varchar(60),
    input_tokens integer,
    output_tokens integer,
    cached_tokens integer,
    billable_input_tokens integer,
    billable_output_tokens integer,
    estimated_cost_usd numeric(14, 8),
    latency_ms bigint,
    finish_reason varchar(80),
    validation_status varchar(40),
    failure_category varchar(120),
    failure_reason text,
    artifact_type varchar(80),
    artifact_storage_key text,
    artifact_checksum varchar(128),
    payload_summary jsonb not null,
    privacy_classification varchar(40) not null,
    redaction_status varchar(40) not null
);

create index idx_ai_events_project_time on ai_observability_events (project_id, occurred_at desc);
create index idx_ai_events_prompt_time on ai_observability_events (prompt_name, occurred_at desc);
create index idx_ai_events_model_time on ai_observability_events (model_name, occurred_at desc);
create index idx_ai_events_failure_time on ai_observability_events (failure_category, occurred_at desc);
create index idx_ai_events_stage_time on ai_observability_events (stage, occurred_at desc);
```

### audit_events

```sql
create table audit_events (
    audit_event_id uuid primary key,
    event_name varchar(120) not null,
    occurred_at timestamp not null,
    received_at timestamp not null,
    actor_user_id uuid,
    actor_role varchar(40),
    target_user_id uuid,
    project_id uuid,
    trace_id varchar(64),
    ip_hash varchar(128),
    user_agent_hash varchar(128),
    outcome varchar(40) not null,
    reason_code varchar(120),
    properties jsonb not null
);

create index idx_audit_events_actor_time on audit_events (actor_user_id, occurred_at desc);
create index idx_audit_events_name_time on audit_events (event_name, occurred_at desc);
create index idx_audit_events_project_time on audit_events (project_id, occurred_at desc);
```

## Event Naming Taxonomy

Use lowercase `domain:object_action`.

Examples:

- `project:created`
- `project:list_view`
- `benchmark:source_submit`
- `benchmark:analysis_start`
- `benchmark:analysis_complete`
- `benchmark:analysis_fail`
- `category:select`
- `intake:form_view`
- `intake:form_submit`
- `planning:question_view`
- `planning:answer_submit`
- `planning:options_ready`
- `brief:view`
- `brief:approve`
- `brief:revision_request`
- `generation:start`
- `generation:complete`
- `generation:fail`
- `artifact:view`
- `artifact:download`
- `llm:call_start`
- `llm:call_complete`
- `llm:call_fail`
- `llm:validation_fail`
- `admin:monitoring_view`

Rules:

- Event name describes what happened, not every context detail.
- Context goes into columns/properties.
- Use `*_start`, `*_complete`, `*_fail` for async work.
- Do not encode category/model/status in event name.
  - Good: `llm:call_complete` + `model_name=gemini-3.1-flash-lite`
  - Bad: `gemini_flash_lite_generation_success`

## Frontend Product Events

### Must Track

Project and route:

- `project:list_view`
- `project:detail_view`
- `project:created`
- `project:cancel_click`

Benchmark:

- `benchmark:source_form_view`
- `benchmark:source_submit`
- `benchmark:analysis_status_view`
- `benchmark:analysis_retry_click`

Category/intake:

- `category:selection_view`
- `category:select`
- `intake:form_view`
- `intake:field_change_summary`
- `intake:form_submit`

Planning:

- `planning:question_view`
- `planning:answer_submit`
- `planning:message_submit`
- `planning:options_view`

Brief:

- `brief:view`
- `brief:approve_click`
- `brief:revision_request_submit`

Generation:

- `generation:start_click`
- `generation:status_view`
- `artifact:view`
- `artifact:download_click`

Monitoring/admin:

- `admin:monitoring_view`
- `admin:grafana_open`

### Do Not Track

- every keystroke
- full text field contents
- raw product description
- uploaded file contents
- OAuth token/cookie/header
- browser full URL with query params
- full benchmark URL if it can include private params

### Safe Properties

- `step`
- `category`
- `source_type`
- `source_domain`
- `duration_bucket`
- `field_count`
- `filled_required_field_count`
- `missing_required_field_count`
- `question_count`
- `variant_count`
- `artifact_type`
- `status`
- `failure_category`
- `client_platform`
- `client_timezone`

## Backend Request Event Policy

Do not store every request body.

Collect:

- route template
- HTTP method
- status code
- latency bucket
- authenticated user id
- project id if route-bound
- trace id
- error code/failure category

Avoid:

- request body
- response body
- query string values
- headers except safe allow-list

Implementation:

- Add a lightweight `ProductEventRecorder`.
- Add explicit service-level event calls at business milestones.
- Avoid a blanket request body logging filter.
- Request-level analytics should be route/status/latency only.

## AI Worker Event Policy

### LLM Call Complete Event

```json
{
  "event_name": "llm:call_complete",
  "stage": "generation",
  "activity_name": "handle_generation_request",
  "prompt_name": "generation_filming_guide_prompt",
  "prompt_version": "2026-05-18",
  "model_name": "gemini-3.1-flash-lite",
  "model_route": "quality",
  "input_tokens": 7143,
  "output_tokens": 2527,
  "cached_tokens": 6679,
  "billable_input_tokens": 464,
  "billable_output_tokens": 2527,
  "estimated_cost_usd": 0.003752,
  "latency_ms": 10497,
  "finish_reason": "STOP",
  "validation_status": "passed",
  "payload_summary": {
    "root_keys": ["hook_strategy", "scenes"],
    "scene_count": 4,
    "max_duration_sec": 30
  }
}
```

### LLM Validation Failure Event

```json
{
  "event_name": "llm:validation_fail",
  "stage": "generation",
  "prompt_name": "generation_filming_guide_prompt",
  "model_name": "gemini-3.1-flash-lite",
  "failure_category": "generation_guide_contract_failed",
  "failure_reason": "duration_check_scene_duration_sum_mismatch",
  "payload_summary": {
    "scene_count": 4,
    "declared_duration_sum_sec": 15,
    "max_duration_sec": 30
  }
}
```

### Payload Storage Policy

Default:

- no raw prompt
- no raw LLM output
- no raw user input

Optional debug mode:

- controlled by environment variable
- admin-only access
- short retention
- redacted before storage
- store reference in Supabase bucket under a private path

Example key:

```text
observability/debug/project/{projectId}/ai-event/{aiEventId}.json
```

## Privacy and Redaction Policy

### Classification

Use `privacy_classification`.

- `PUBLIC_METADATA`
  - model name, prompt name, status, source type
- `INTERNAL_OPERATIONAL`
  - trace id, workflow id, latency, failure category
- `USER_BEHAVIOR`
  - step view, click, source domain, selected category
- `USER_CONTENT_SUMMARY`
  - count/bucket/derived summary of user input
- `SENSITIVE_DEBUG`
  - redacted raw-ish debug snapshots, disabled by default

### Redaction Rules

Always redact:

- access token
- refresh token
- cookies
- API keys
- Supabase service role key
- Google/Gemini keys
- email unless explicitly needed
- phone number
- address
- payment info
- full user prompt/free text
- benchmark URL query string

URL handling:

- store `source_domain`
- store `source_type`
- store normalized public URL only if product needs it
- remove query string unless explicitly required

Input handling:

- store counts and buckets:
  - text length bucket
  - field filled count
  - missing slot names
  - category
- do not store exact user wording in analytics events.

## Grafana Dashboard Plan

### Operations Overview Additions

Add panels:

- API 4xx rate
- API 5xx rate
- API request rate stat
- API disk usage
- API inode usage
- API container memory top
- Monitoring stack memory
- Hikari active/idle/pending/max
- JVM GC pause
- Prometheus target health table

### Logs Overview Redesign

Change layout from only raw logs to:

1. Summary row
   - API errors last 15m
   - Worker failures last 15m
   - Monitoring errors last 15m
   - Gemini calls last 15m
   - LLM validation failures last 15m

2. Trend row
   - logs by service
   - errors by service
   - API internal errors over time
   - worker failures over time
   - Gemini calls over time

3. Raw logs row
   - API error logs
   - worker failure logs
   - Gemini call logs
   - planning/generation failure logs
   - monitoring stack errors
   - Nginx access/error logs after collection is added

4. Drilldown links
   - trace id search
   - project id search
   - workflow id search
   - prompt name search

### Product Funnel Dashboard

Panels:

- projects created per day
- benchmark submitted per day
- benchmark completed/fail rate
- category selection distribution
- intake submit rate
- planning options ready rate
- brief approval rate
- generation start/complete/fail rate
- funnel conversion:
  - project created
  - benchmark submitted
  - benchmark ready
  - intake submitted
  - planning ready
  - brief approved
  - generation completed

### AI Cost and Quality Dashboard

Panels:

- LLM calls by model
- LLM calls by prompt
- total estimated cost by model/prompt/day
- p95 LLM latency by prompt
- validation failure rate by prompt
- token usage by prompt
- cache hit ratio by prompt/model
- generation guide failure reasons
- slot readiness failure reasons
- PT1 missing slot repair count

## Alerts Plan

### Metric Alerts

Add:

- API host memory > 80% for 10m warning
- API host memory > 90% for 5m critical
- API disk > 80% for 10m warning
- API disk > 90% for 5m critical
- API 5xx rate > 5% for 5m critical
- API p95 > 1.5s for 5m warning
- API p95 > 3s for 5m critical
- Hikari pending > 0 for 3m warning
- Hikari active near max for 5m warning
- Worker heartbeat stale
- GPU VRAM > 85% warning
- GPU temp > 80C warning, >85C critical

### Log-Based Alerts

Keep initial thresholds conservative:

- API internal error count > 5 in 5m
- Worker exception count > 3 in 5m
- `GenerationGuideLLMError` > 2 in 10m
- `SlotReadinessEvaluationError` > 2 in 10m
- `Query requires transaction` appears
- monitoring container errors > 20 in 10m

### Product/AI Event Alerts

- benchmark failure rate > 30% over last 20 events
- generation failure rate > 20% over last 10 events
- LLM validation failure rate by prompt > 15%
- estimated cost per generation > threshold
- p95 generation duration > threshold

## Implementation Phases

### Phase 0: Safety and Schema Decisions

Tasks:

- Define `TelemetryPrivacyClassification`.
- Define `TelemetryRedactionStatus`.
- Define event naming rules in docs.
- Define redaction utility contract.
- Decide retention:
  - product_events: 180 days initially
  - ai_observability_events: 180 days initially
  - audit_events: 365 days initially
  - debug snapshots: 7 to 14 days, default disabled

Acceptance:

- No implementation stores raw payload by default.
- All event payloads pass redaction policy.

### Phase 1: Database Event Tables

Tasks:

- Add entities:
  - `ProductEvent`
  - `AiObservabilityEvent`
  - `AuditEvent`
- Add repositories.
- Add service:
  - `ProductEventRecorder`
  - `AiObservabilityEventRecorder`
  - `AuditEventRecorder`
- Add tests for:
  - jsonb round trip
  - indexes visible through generated DDL smoke
  - redaction required before save

Notes:

- Since DB is not in mature production migration mode yet, DDL can be entity-driven with `ddl-auto=update`.
- Still document schema explicitly for future migration.

Acceptance:

- Events can be persisted and queried by event_name/time/user/project/prompt.

### Phase 2: Spring Product Events

Tasks:

- Emit project lifecycle product events from existing service milestones.
- Reuse existing `ProjectEvent` for timeline, but write analytics-specific rows separately.
- Add route-level event only for important user actions, not every request body.
- Add admin monitoring audit events.

Initial events:

- `project:created`
- `benchmark:source_submit`
- `benchmark:analysis_complete`
- `benchmark:analysis_fail`
- `category:select`
- `intake:form_submit`
- `planning:options_ready`
- `brief:approve`
- `generation:start`
- `generation:complete`
- `generation:fail`
- `admin:monitoring_view`

Acceptance:

- Creating a project produces both timeline event and product event.
- Sensitive fields are not stored in product event payload.

### Phase 3: Worker AI Observability Events

Tasks:

- Add worker-side event sink client to Spring internal API.
- Use current LLM metadata already available in `GeminiClient` logs:
  - prompt name
  - model
  - token usage
  - cost estimate
  - latency
  - finish reason
  - root keys
  - validation status
- Emit:
  - `llm:call_complete`
  - `llm:call_fail`
  - `llm:validation_fail`
  - `artifact:generated`
- Add retry-safe internal API endpoint with idempotency key.

Internal endpoint:

```text
POST /internal/v1/observability/ai-events
Authorization: Bearer <APP_INTERNAL_WORKER_PROGRESS_TOKEN>
```

Idempotency key:

```text
ai-event:{workflow_id}:{run_id}:{activity_id}:{attempt}:{prompt_name}:{event_name}
```

Acceptance:

- One generation run records LLM call complete events.
- Validation failure records structured failure reason.
- Duplicate retry does not create duplicate rows.

### Phase 4: Frontend Product Event Ingestion

Tasks:

- Add authenticated endpoint:

```text
POST /api/v1/events/product
```

- Batch format:

```json
{
  "events": [
    {
      "eventName": "planning:answer_submit",
      "eventVersion": 1,
      "occurredAt": "2026-05-18T12:00:00Z",
      "projectId": "...",
      "sessionId": "...",
      "routeTemplate": "/projects/:projectId/planning",
      "workflowStep": "PLANNING",
      "properties": {
        "answer_count": 3,
        "missing_slot_count": 1
      }
    }
  ]
}
```

- Server fills user_id from authentication.
- Server rejects unknown event names or unsupported property keys.
- Server redacts and bounds properties.

Acceptance:

- Frontend can send batch events.
- Unknown event name returns 400.
- Body exceeding size limit returns 413/400.

### Phase 5: Loki and Logs Overview Upgrade

Tasks:

- Add Nginx access/error log collection through API-side Alloy.
- Fix or remove `temporal-server` panel until label exists.
- Add logs summary stat panels.
- Add logs by service/error trend panels.
- Keep raw log panels below summary/trend.
- Add smoke check for expected Loki labels:
  - `api-server`
  - `bukae-ai-worker`
  - `monitoring`
  - `nginx` after added
  - `temporal-server` only when confirmed

Acceptance:

- Logs Overview shows summary counts at top.
- Nginx errors are searchable.
- Empty Temporal panel is not left misleading.

### Phase 6: Grafana Product and AI Dashboards

Tasks:

- Add `Bukae Product Funnel Overview`.
- Add `Bukae AI Cost and Quality Overview`.
- Add dashboard links from admin monitoring page.
- Use PostgreSQL datasource only if acceptable; otherwise expose Spring admin aggregate API and scrape custom metrics.

Recommended first implementation:

- Use Spring aggregate endpoints rather than exposing DB directly to Grafana.
- Export key aggregates as Prometheus metrics where natural.

Acceptance:

- Admin can see funnel conversion and AI failure/cost trends without querying raw DB.

### Phase 7: Alerting and Runbook

Tasks:

- Add Prometheus alert rules for memory/disk/API/worker/AI validation.
- Add Slack alert messages with Grafana links.
- Add runbook docs:
  - high API memory
  - high disk usage
  - worker down
  - LLM validation failure spike
  - benchmark source failures

Acceptance:

- Alert message includes dashboard link and recommended first command/query.

## Concrete First Sprint

Recommended immediate implementation order:

1. Add DB tables/entities for `product_events`, `ai_observability_events`, `audit_events`.
2. Add redaction utility and event schema registry.
3. Add Spring `ProductEventRecorder` and emit server-side lifecycle events.
4. Add worker internal AI event ingestion endpoint.
5. Emit LLM call complete/fail/validation fail from `bukae-ai`.
6. Redesign `bukae-logs.json` with summary/trend/raw sections.
7. Add Nginx log collection.
8. Add disk/container memory panels to Operations Overview.
9. Add Product Funnel and AI Cost/Quality dashboards.
10. Update smoke check to validate:
    - Prometheus resource queries
    - Loki labels
    - new dashboard presence
    - event recording endpoint health

## Risk Register

### Risk: Sensitive Data Leakage

Impact:

- High.

Mitigation:

- No raw body logging.
- Redaction before persistence.
- Event schema allow-list.
- Log injection sanitization.
- Debug snapshots disabled by default.

### Risk: Loki Cardinality Explosion

Impact:

- High for memory/disk/query performance.

Mitigation:

- Keep user/project/trace/workflow out of labels.
- Use LogQL text search or structured parsing.
- Add smoke check for label values and stream count.

### Risk: Product Event Spam

Impact:

- Medium.

Mitigation:

- Do not track every keystroke.
- Batch frontend events.
- Rate limit ingestion endpoint.
- Keep event taxonomy small.

### Risk: AI Event Volume Growth

Impact:

- Medium.

Mitigation:

- One event per LLM call and validation outcome.
- No per-token/per-scene event explosion.
- Store derived summaries, not raw output.

### Risk: Misleading Dashboards

Impact:

- Medium.

Mitigation:

- Avoid empty panels.
- Validate every dashboard query in smoke check.
- Use aggregated single-sample stat queries where appropriate.

## Validation Plan

### Unit Tests

- Redaction utility removes secrets.
- Product event schema rejects unknown properties.
- AI event idempotency prevents duplicates.
- Audit event recorder stores expected actor/outcome.

### Integration Tests

- Postgres jsonb round trip for all event tables.
- Internal worker event endpoint auth required.
- Product event endpoint auth required.
- Oversized payload rejected.

### Smoke Checks

Add to `ops/monitoring/smoke-check.sh`:

- product dashboard exists
- AI dashboard exists
- logs dashboard summary queries return success
- Loki labels include expected services
- API disk query returns a sample
- API container memory query returns a sample or explicit warning

### Manual Checks

- Create project.
- Submit benchmark.
- Submit intake.
- Trigger generation.
- Verify:
  - project timeline event exists
  - product event exists
  - AI observability event exists
  - logs contain trace id
  - Grafana panels update

## Completion Criteria

This plan can be moved to `completed` when:

- Product events are stored for core project funnel.
- AI observability events are stored for LLM calls and validation failures.
- Logs Overview has summary/trend/raw sections.
- Nginx logs are collected.
- Operations Overview includes disk and memory attribution panels.
- Product Funnel dashboard exists.
- AI Cost and Quality dashboard exists.
- Smoke check validates the main dashboards and Loki labels.
- No raw secrets, cookies, tokens, or full request/response bodies are stored by default.
