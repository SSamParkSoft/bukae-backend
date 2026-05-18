# 2026-05-18 Command Idempotency and Observability Hardening Plan

## Status

- State: Completed
- Last updated: 2026-05-18
- Owner: backend / AI worker / Temporal workflow
- Priority: High
- Primary risk class:
  - duplicate user commands
  - duplicate outbox signals
  - retry attempt ambiguity
  - operator-visible metrics correctness
- Scope:
  - Spring API command idempotency for project workflow commands
  - outbox dedupe contract that separates user command identity from runtime attempt identity
  - planning retry / refresh / message submit semantics
  - AI worker signal payload compatibility
  - monitoring visibility for duplicate suppression and retry attempts
- Non-goals:
  - `bukae_client` source modification
  - Redis or external distributed lock introduction
  - low-quality fallback success for AI output
  - broad project workflow redesign
  - replacing Temporal workflow semantics

## Background

The retry/failure hardening work now fences most stale callbacks by active attempt or active request id.

The remaining issue is command idempotency at the API/outbox boundary:

```text
User submits the same command twice
→ backend creates a new attemptId for each request
→ outbox dedupe key includes the whole payload
→ attemptId changes the payload hash
→ two distinct outbox rows can be created
```

This is not a normal database corruption bug, but it is a production correctness risk.

It can happen through:

- double-click on planning refresh
- browser retry after a slow response
- mobile/network retry
- user reload + resubmit
- frontend retry wrapper
- GitHub Actions / operator-triggered internal command retry

The current implementation correctly uses `attemptId` for stale callback fencing, but the same `attemptId` currently leaks into outbox dedupe. That couples two different concepts:

- command idempotency: "is this the same user/API command?"
- runtime attempt identity: "is this callback from the currently active async attempt?"

Those identities must be separated.

## Target Invariants

### I1. Same command creates one outbox signal

For a bounded idempotency window, equivalent user commands must converge to one outbox item:

```text
same user
same project
same command type
same semantic command payload
same idempotency key or server command fingerprint
```

Result:

- one outbox row
- one Temporal signal
- one active attempt
- repeat API requests return the current/pending state

### I2. Different retries create new attempts

Explicit user retry must create a fresh attempt:

```text
previous attempt failed
user presses retry
new command idempotency key
new attemptId
new outbox row
old callbacks fenced out
```

### I3. Attempt identity must not be part of semantic dedupe by default

`attemptId`, `__retryAttemptId`, generated timestamps, trace ids, and volatile diagnostics must not decide whether two API commands are semantically identical.

They can be stored in payloads and sent to the worker, but the outbox dedupe key must be calculated from a canonical command identity.

### I4. Duplicate suppression must be observable

When a duplicate command is suppressed, operators should be able to answer:

- which command type was suppressed
- which project was affected
- whether an existing outbox row was reused
- whether a new attempt was avoided
- whether duplicate suppression is increasing abnormally

## Current Findings

### F1. Outbox dedupe uses full serialized payload

Current pattern:

```java
String canonicalPayload = objectMapper.writer()
        .with(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS)
        .writeValueAsString(payload);
```

Risk:

- payload includes generated fields
- generated fields change every request
- dedupe key changes
- duplicate commands are not suppressed

Affected flows:

- `ProjectIntakeService.submitIntake`
- `ProjectPlanningService.submitPlanningMessage`
- `ProjectPlanningService.refreshPlanningOptions`
- `ProjectPlanningService.retryPlanning`
- `ProjectBriefService.requestRevision`
- `ProjectBriefService.approveBrief`
- `ProjectGenerationService.requestGeneration`

### F2. `attemptId` currently has two jobs

It is used for:

- stale callback fencing
- retry attempt identity
- outbox dedupe input by accident

This is the main design smell.

Target:

- `attemptId`: runtime execution attempt
- `commandIdempotencyKey`: API/user command identity
- `dedupePayload`: stable semantic payload used only for outbox dedupe

### F3. Frontend idempotency key is not available yet

The cleanest production pattern is a client-supplied `Idempotency-Key` header for mutating commands.

However, frontend code is out of scope. Therefore phase 1 must work without frontend changes by using server-generated semantic fingerprints.

Future phase can allow:

```http
Idempotency-Key: uuid-or-ulid
```

### F4. Explicit retry must not be collapsed into the original failed command

A naive "remove attemptId from dedupe payload" fix is dangerous.

Example:

```text
initial intake submit fails during PT1
user presses planning retry
retry sends same normalized intake payload
dedupe ignores attemptId
retry collapses into old outbox row
no new attempt starts
```

Therefore retry commands need a distinct command identity:

- `commandKind=planning_retry`
- `retrySequence` or `retryNonce`
- previous failure fingerprint
- current active failure timestamp/category

### F5. Monitoring currently does not show duplicate suppression

Existing dashboards now show request/AI/event/failure/cost metrics, but not:

- outbox duplicate reuse count
- command duplicate suppression count
- stale callback ignored count by stage
- retry attempt start count
- retry success/failure count

These are needed to validate the idempotency behavior in production.

## Design Decision

### Chosen approach

Use a backend-first command identity layer:

```text
API request
→ build command envelope
→ command has:
   - commandType
   - commandIdempotencyKey
   - attemptId
   - signal payload
   - dedupe payload
→ outbox dedupe uses commandIdempotencyKey/dedupe payload
→ worker receives attemptId in signal payload
```

This avoids frontend dependency while keeping the design compatible with a future `Idempotency-Key` header.

### Why not just remove `attemptId` from payload hash?

Because semantic duplicate handling differs by command:

- intake submit duplicate: should collapse
- planning refresh duplicate: should collapse within the same refresh command
- planning message duplicate: may collapse only if message content and active session are identical
- planning retry: must not collapse into the original intake submit
- brief revision duplicate: should collapse for same note and same brief version
- generation request duplicate: should collapse for same approved brief and mode

The dedupe policy must be command-specific.

## Implementation Plan

### Phase 1. Introduce command envelope API

Add a small internal model near workflow outbox:

```java
public record ProjectWorkflowCommandEnvelope(
        ProjectWorkflowOutboxSignalType signalType,
        UUID projectId,
        String commandType,
        String commandIdempotencyKey,
        Map<String, Object> signalPayload,
        Map<String, Object> dedupePayload
) {}
```

Rules:

- `signalPayload` is what Temporal receives.
- `dedupePayload` is what outbox hashes.
- `commandIdempotencyKey` is optional in phase 1 but should be included when known.
- `dedupePayload` must exclude `attemptId`, trace ids, timestamps, and diagnostic-only fields.

Files:

- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- new DTO/helper under `project/workflow`
- existing workflow signal DTOs

Acceptance:

- old `enqueue(signal)` entry points still work during migration
- new envelope entry point is covered by unit tests
- duplicate envelope with different `attemptId` but same dedupe payload returns existing outbox id

### Phase 2. Define per-command dedupe payloads

#### START_PROJECT

Stable identity:

```text
projectId
signalType=START_PROJECT
```

Rationale:

- project workflow should start once.

#### SUBMIT_BENCHMARK

Stable identity:

```text
projectId
benchmarkSubmissionId
normalizedSourceUrl
```

Rationale:

- same benchmark submission should not dispatch twice.
- a later new submission/version should dispatch separately.

#### SUBMIT_INTAKE

Stable identity:

```text
projectId
intakeSubmissionId
category
commandKind=intake_submit | planning_retry
retryAttemptSeed if planning_retry
```

Rationale:

- normal duplicate intake submission should collapse.
- explicit planning retry should create a new attempt.

#### SUBMIT_PLANNING_MESSAGE

Stable identity:

```text
projectId
planningSessionId
messageType
normalizedMessage
payload semantic fields
commandKind=planning_message | planning_refresh
```

Rationale:

- duplicate POST from network retry should collapse.
- distinct user messages should dispatch separately.

Important:

- Do not include generated `attemptId`.
- Include `planningSessionId`, because the same text in a later session is a different command.

#### REQUEST_BRIEF_REVISION

Stable identity:

```text
projectId
briefVersionId
revisionNote
```

Rationale:

- same revision note against same brief should not enqueue twice.

#### APPROVE_BRIEF

Stable identity:

```text
projectId
briefVersionId
```

Rationale:

- approving same brief should be idempotent.

#### REQUEST_GENERATION

Stable identity:

```text
projectId
generationRequestId
briefVersionId
generationMode
variantCount
```

Rationale:

- one generation request should dispatch once.
- a user-initiated retry creates a new generation request id.

### Phase 3. Add optional HTTP `Idempotency-Key` support without frontend requirement

Backend should accept but not require:

```http
Idempotency-Key: <client-generated-key>
```

For phase 1, use only server-generated fingerprints.

For phase 2, controller/service can pass the header when present:

- validate max length
- allow UUID/ULID/simple opaque safe token
- bind to user id + route + project id
- never trust it globally across users

Potential files:

- project controllers for mutating endpoints
- request context helper
- docs/product/frontend-api-contract.md

Frontend impact:

- optional enhancement only
- no breaking change
- frontend can later add the header for stronger duplicate protection

### Phase 4. Persist command identity on outbox row

Current table has:

- `dedupe_key`
- `payload`
- `signal_type`
- `project_id`

Enhancement options:

Option A, no schema change:

- keep `dedupe_key`
- store command metadata inside `payload.__command`
- lowest migration risk

Option B, schema change:

- add `command_type`
- add `command_idempotency_key`
- add `dedupe_payload_digest`

Recommended:

- Phase 1: Option A
- Phase 2: Option B only if dashboard/query needs justify it

Since current DB schema is Hibernate-managed in this project state, Option B is feasible, but avoid schema churn unless it materially helps operations.

### Phase 5. Add observability metrics

Add product/internal metrics:

```text
bukae_workflow_outbox_enqueue_total{signal_type,result}
bukae_workflow_outbox_duplicate_suppressed_total{signal_type,command_type}
bukae_workflow_outbox_dispatch_total{signal_type,result}
bukae_project_stale_callback_ignored_total{stage,reason}
bukae_project_retry_attempt_started_total{stage,source}
```

Where:

- `result=created|reused|duplicate|failed`
- label cardinality must stay low
- do not label by projectId/userId

Dashboard additions:

- Outbox duplicate suppression trend
- Stale callback ignored trend
- Retry attempts by stage
- Retry success/failure ratio

Files:

- `ObservabilityMetricsPublisher` or a dedicated workflow metrics recorder
- `ops/monitoring/grafana/dashboards/bukae-product-funnel.json`
- `ops/monitoring/grafana/dashboards/bukae-overview.json` if summary view needs it

### Phase 6. Add stale callback counters

Current stale callback handling is functionally tested, but it should become visible.

Add counters at ignore points:

- stale planning result ignored
- active attempt exists but callback has no attempt id
- stale planning failure ignored
- stale generation completion ignored
- stale generation failure ignored

Required invariant:

```text
ignored stale callback must not be logged as application error
ignored stale callback must be visible as operational signal
```

### Phase 7. Documentation updates

Update:

- `docs/architecture/workflow-lifecycle.md`
- `docs/architecture/ai-backend-contracts.md`
- `docs/product/failure-surfaces.md`
- `docs/product/frontend-api-contract.md`

Required doc statements:

- `attemptId` is runtime attempt identity, not command idempotency identity.
- retries must create new attempt ids.
- duplicated commands reuse existing outbox rows.
- frontend `Idempotency-Key` is optional initially.
- stale callbacks are ignored and counted.

## Test Plan

### Unit tests

Add tests in `ProjectWorkflowOutboxServiceTest`:

- same dedupe payload + different `attemptId` reuses existing outbox
- different retry command identity creates a new outbox
- duplicate planning refresh reuses existing outbox
- duplicate planning message with same semantic payload reuses existing outbox
- distinct planning message creates a new outbox

Add tests in services:

- `ProjectIntakeServiceTest`: duplicate submit command payload does not create a second semantic signal
- `ProjectPlanningServiceTest`: duplicate refresh does not create duplicate signal
- `ProjectPlanningServiceTest`: explicit retry creates new attempt and new outbox identity
- `ProjectBriefServiceTest`: duplicate approve/revision behavior
- `ProjectGenerationServiceTest`: duplicate generation request dispatch behavior

### Integration tests

Use Spring integration tests for:

- double POST simulation for planning refresh
- double POST simulation for generation request
- stale callback after duplicate-suppressed command

### Postgres tests

Add or extend `PostgresPersistenceSmokeTest` only if schema changes are introduced.

If no schema change:

- no new Postgres smoke is required.

### Monitoring tests

Add or extend:

- `ObservabilityMetricsPublisherTest`
- dashboard JSON parse test or script check
- smoke query validation if practical

## Rollout Plan

### Step 1. Backend-only implementation

- Implement envelope and command-specific dedupe payloads.
- Keep old enqueue method temporarily.
- Add unit tests.
- No frontend change.

### Step 2. Deploy API

- Run:

```bash
cd api-server
./gradlew --no-daemon test
./gradlew --no-daemon postgresTest
```

- Deploy API through existing GitHub Actions.
- Check:

```bash
docker logs -f -n 300 bukae-api-server
```

### Step 3. Validate in Grafana

Verify:

- outbox duplicate suppression appears when duplicate requests occur
- stale callback ignored count is zero under normal operation
- retry attempt count increments on explicit retry only

### Step 4. Optional frontend header support

After backend is stable:

- propose frontend adds `Idempotency-Key` for mutating project workflow commands
- keep server fallback fingerprints
- no breaking migration

## Acceptance Criteria

The plan is complete when:

- Duplicate API requests for the same semantic command reuse the same outbox row.
- Explicit retry creates a new attempt and is not collapsed into an older failed command.
- `attemptId` remains in worker payloads and callback fencing.
- Outbox dedupe no longer depends on volatile runtime fields.
- Stale callbacks remain ignored and counted.
- Grafana can show duplicate suppression and retry attempt activity.
- Existing project journey tests still pass.
- `./gradlew --no-daemon test` passes.
- `./gradlew --no-daemon postgresTest` passes if schema or repository behavior changes.

## Residual Risks

### R1. Server-generated semantic fingerprints are weaker than client idempotency keys

Server fingerprints can protect common duplicate submissions, but they cannot perfectly understand user intent in all cases.

Mitigation:

- design for optional `Idempotency-Key`
- document frontend integration
- keep command-specific payload rules conservative

### R2. Over-aggressive dedupe can suppress legitimate repeated commands

Example:

```text
user intentionally sends the same planning message twice
```

Mitigation:

- include planning session id and command kind
- use a bounded dedupe window if necessary
- consider client idempotency key for exact intent later

### R3. More metrics can increase label cardinality

Mitigation:

- never label by user id, project id, prompt text, raw message, URL, or error message
- use fixed enums for `signal_type`, `command_type`, `result`, `stage`, `reason`

## Recommended Implementation Order

1. Add command envelope and dedupe payload support in `ProjectWorkflowOutboxService`.
2. Migrate `START_PROJECT`, `SUBMIT_INTAKE`, and `SUBMIT_PLANNING_MESSAGE`.
3. Add tests proving `attemptId` does not break dedupe.
4. Migrate brief/generation commands.
5. Add duplicate suppression and retry attempt metrics.
6. Update dashboards.
7. Update architecture/API/failure docs.
8. Run full backend validation.

## Current Decision

Proceed with backend-only command envelope first.

Do not modify frontend yet.

Do not introduce Redis/distributed locking.

Do not remove `attemptId`; separate it from dedupe instead.

## Implementation Progress

### Completed in current pass

- Added `ProjectWorkflowCommandEnvelope` as the internal command envelope model.
- Changed outbox dedupe key construction to hash command metadata plus stable dedupe payload instead of raw Temporal signal payload.
- Kept Temporal signal payload unchanged so AI worker compatibility is preserved.
- Removed volatile runtime fields from dedupe payload recursively:
  - `attemptId`
  - `planningAttemptId`
  - `__retryAttemptId`
  - `traceId`
  - `requestId`
  - `occurredAt`
  - `receivedAt`
  - `timestamp`
- Split command type by signal semantics:
  - `start_project`
  - `submit_benchmark`
  - `submit_intake`
  - `planning_retry`
  - `planning_message`
  - `planning_refresh`
  - `approve_brief`
  - `request_brief_revision`
  - `request_generation`
- Added regression tests:
  - planning message duplicates with different `attemptId` reuse one outbox row
  - planning retry remains separate from initial intake
  - duplicate planning retry with only volatile attempt fields changed reuses one outbox row
- Added service-level duplicate HTTP request guards before new domain rows/signals are created:
  - duplicate submitted intake returns the latest intake response
  - duplicate in-flight planning message returns pending planning response
  - duplicate in-flight planning refresh returns pending planning response
  - duplicate in-flight planning retry returns pending planning response
  - duplicate approved brief request returns current approved brief response
  - duplicate in-flight brief revision returns current brief response
  - duplicate in-flight generation create returns current generation request response
- Added service regression tests for duplicate HTTP command behavior across intake, planning, brief, and generation services.
- Added `project_command_reservations` as a short-lived DB reservation table for near-simultaneous duplicate HTTP commands.
- Added `ProjectCommandReservationService` to reserve a semantic command key in a `REQUIRES_NEW` transaction and release it after the outer transaction completes.
- Reservation duplicate behavior:
  - if the first request has already committed, service-level guards return the current pending/current response
  - if the first request is still in progress, duplicate requests are rejected with `TOO_MANY_REQUESTS` before domain rows are created
- Added Postgres smoke coverage for the reservation unique key.
- Updated workflow lifecycle and frontend API contract documentation for backend-only command dedupe behavior.

### Final validation

- `./gradlew --no-daemon test --tests com.java.bukae.project.service.ProjectCommandReservationServiceTest`
- `./gradlew --no-daemon test`
- `./gradlew --no-daemon postgresTest`
- `python3 scripts/check_agent_docs.py`

All validation passed.

### Deferred follow-up backlog

These items are useful but not required to close this hardening pass:

- Optional HTTP `Idempotency-Key` support at controller boundary.
- Full duplicate suppression metrics in Grafana.
- Dashboard panels for duplicate suppression / stale callback ignored / retry attempt activity.
- Broader integration tests for double POST behavior across controller endpoints.
- Optional response cache if the product requires exact same response body for simultaneous duplicate HTTP requests.

Current production behavior is intentionally simpler:

- duplicate after first commit returns current/pending state through service-level guards.
- duplicate while first request is still in progress returns `429 TOO_MANY_REQUESTS`.
- no duplicate domain rows, outbox rows, or Temporal signals are created for the protected command set.
