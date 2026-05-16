# 2026-05-16 Spring Risk Remediation Plan

## Status

- State: Completed
- Owner: backend
- Scope: defects and operational risks found during the 2026-05-16 Spring backend review.
- Primary goal: remove the remaining correctness, idempotency, alerting, and deployment risks before calling the Spring API production-ready.
- Non-goal: frontend code changes.
- Non-goal: reintroducing Flyway immediately while the database is still disposable pre-production.
- Non-goal: changing public API response shapes unless explicitly called out in this document.

## Completion Summary

- Closed on 2026-05-16.
- The implementation covered workflow outbox dispatch correctness, cancel-safe workflow start, Temporal run id preservation, runtime callback receipt idempotency, Slack payload sanitization, deploy rollback hardening, and structured JWT expired-token mapping.
- The remaining items below are tracked as operational or future-contract risks, not as active implementation blockers.

## Implementation Progress

- Phase 1 done: `DISPATCHING` workflow outbox rows are no longer dispatchable until lease recovery marks them `FAILED`.
- Phase 2 done: delayed `START_PROJECT` outbox dispatch now checks project state and dead-letters cancelled/missing/non-created projects before calling Temporal.
- Phase 3 done: `WorkflowExecutionAlreadyStarted` retry paths preserve an existing `activeRunId` when Temporal cannot return a run id.
- Phase 4 done: worker callbacks now use a dedicated `project_runtime_callback_receipts` table with unique idempotency keys before side effects.
- Phase 4 hardening done: planning/generation callback keys use canonical JSON checksums instead of `Map.toString()`, and generation failure callbacks no longer fall back to the latest request when an explicit `generationRequestId` is stale.
- Phase 5 done: Slack alert body snippets are disabled by default and, when explicitly enabled, pass through recursive JSON/query sanitization.
- Phase 6 done: API deploy now captures the previous container image/env snapshot and uses Docker health status for rollback decisions.
- Phase 7 done: JWT expired-token mapping uses structured `JwtValidationException`/`OAuth2Error` data before message fallback.
- Phase 8 remains policy-only: Hibernate `update` is still accepted only because the current Supabase database is disposable pre-production.

## Remaining Risks

- Workflow outbox enqueue still relies on the DB unique key for duplicate dedupe. The dispatch path is hardened, but a fully concurrent duplicate enqueue race should be revisited if the API starts accepting repeated identical commands at high QPS.
- Runtime callback keys are currently Spring-derived for backward compatibility. A future AI worker contract should send an explicit `idempotencyKey` per callback so retry identity does not depend on payload-derived fields.
- Deployment rollback now restores the previous image/env snapshot when available, but the first production run after this change should be watched through SSM output because rollback behavior depends on the previous container having inspectable env metadata.

## Review Summary

The current backend passes the main verification suite:

```bash
cd api-server
./gradlew --no-daemon test postgresTest bootJar
```

The passing tests are not enough to close the current release. The review found risks that are mostly about runtime ordering, retry semantics, and operational visibility:

- Workflow outbox can dispatch the same row twice because `DISPATCHING` rows are still eligible in `takeForDispatch()`.
- A cancelled project can be started later if a delayed `START_PROJECT` outbox retry fires after cancellation.
- `WorkflowExecutionAlreadyStarted` can erase an already-known Temporal run id.
- Runtime callback dedupe is tied to mutable project status and can fail for late retries.
- Slack alerts can leak request payload fields that are not covered by the current regex scrubber.
- Deployment rollback reuses the new env file, so config/secrets failures are not actually rolled back.
- Deployment health probe assumes the host has `wget`.
- JWT expired-token mapping parses exception message text.
- Hibernate `update` is acceptable only under the current disposable DB assumption, but must be explicitly marked as a pre-production policy.

## Priority Table

| Priority | Risk | Impact | Target |
| --- | --- | --- | --- |
| P0 | Outbox can dispatch `DISPATCHING` rows again | Duplicate Temporal start/signal under scheduler + afterCommit race | Only `PENDING` and `FAILED` rows are dispatchable |
| P0 | Cancelled project can later start from delayed `START_PROJECT` | User-visible cancelled workflow can revive | `START_PROJECT` checks project state before Temporal call |
| P0 | Slack request body can leak secrets | Sensitive data may leave the system through alerting | Metadata-only by default; body snippets opt-in and scrubbed |
| P1 | `runId` can be overwritten with null | Project loses live workflow run observability | Preserve existing run id when retry cannot resolve one |
| P1 | Callback dedupe depends on mutable project status | Late retries can create duplicate records or regress state | Durable idempotency keys for worker callbacks |
| P1 | Deploy rollback reuses new env | Rollback cannot recover from bad config | Capture old env or make env rollback limitations explicit |
| P1 | Deploy health assumes host `wget` | False deploy failures on minimal host | Use Docker health or preflight `curl/wget` |
| P2 | Expired JWT detection parses message text | Error code can drift after dependency changes | Use structured OAuth2 error data |
| P2 | Schema policy is pre-prod only but named `prod` | Misleading production posture | Document and gate migration transition criteria |

## Design Principles

1. Treat Temporal workflow calls as at-least-once side effects.
2. A row in `DISPATCHING` is leased work, not available work.
3. Cancellation is terminal for workflow start.
4. Idempotency must use durable identifiers, not current aggregate status.
5. Alerting should prefer actionable metadata over raw payloads.
6. Deployment rollback must define exactly what it can and cannot roll back.
7. Tests must encode the failure mode, not only the happy path.
8. Comments should explain invariants and operational tradeoffs, not restate code.

## Phase 1 - Outbox Dispatch Correctness

### Goal

Prevent duplicate Temporal dispatch under concurrent after-commit dispatch and scheduled dispatch.

### Current Risk

`ProjectWorkflowOutboxService.takeForDispatch()` currently filters only terminal rows:

- `DISPATCHED`
- `DEAD_LETTERED`

That means `DISPATCHING` is still considered dispatchable. If after-commit dispatch marks a row as `DISPATCHING` and the scheduler sees the same row before it is marked `DISPATCHED`, the second dispatcher can lock the row and call Temporal again.

### Target Behavior

- `PENDING`: dispatchable.
- `FAILED`: dispatchable only when `nextAttemptAt <= now`.
- `DISPATCHING`: not dispatchable.
- stale `DISPATCHING`: converted to `FAILED` only by lease recovery.
- `DISPATCHED`: terminal.
- `DEAD_LETTERED`: terminal.

### Implementation Steps

1. Add a domain method on `ProjectWorkflowOutbox`.
   - Suggested name: `isDispatchable(LocalDateTime now)`.
   - It should return true only for:
     - `PENDING`
     - `FAILED` with `nextAttemptAt <= now`
2. Update `ProjectWorkflowOutboxService.takeForDispatch()`.
   - After `findByIdForUpdate()`, filter by `isDispatchable(now)`.
   - Do not call `markDispatching()` for `DISPATCHING`.
3. Keep stale recovery separate.
   - `recoverStaleDispatchingItems()` remains the only path that converts stale `DISPATCHING` into `FAILED`.
4. Add unit coverage.
   - `takeForDispatch_shouldSkipAlreadyDispatchingRow`.
   - `dispatchDueOutbox_shouldNotDispatchFreshDispatchingRowEvenIfSelectedByRepository`.
   - `dispatchDueOutbox_shouldDispatchRecoveredLeaseOnlyAfterRecovery`.
5. Add a concurrency-style unit test if possible.
   - Simulate first lock changing status to `DISPATCHING`.
   - Simulate second lock reading `DISPATCHING`.
   - Verify gateway called once.

### Files

- `api-server/src/main/java/com/java/bukae/project/entity/ProjectWorkflowOutbox.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`

### Acceptance Criteria

- `DISPATCHING` rows are never sent directly.
- Stale rows are retried only after lease expiry recovery.
- Tests fail on the current implementation and pass after the change.

## Phase 2 - Cancel-Safe START_PROJECT

### Goal

Prevent delayed workflow start from reviving a cancelled project.

### Current Risk

`ProjectService.cancelProject()` marks the project cancelled and sends Temporal cancel to the deterministic workflow id. If the workflow was never actually started because `START_PROJECT` outbox dispatch was delayed or failed, a later retry can still start the workflow.

### Target Behavior

- `START_PROJECT` dispatch is allowed only while project status is `CREATED`.
- If the project is `CANCELLED`, `FAILED`, or already past creation, the start row becomes terminal without calling Temporal.
- Cancellation does not need to delete history; it should make future start side effects impossible.

### Implementation Steps

1. Add a `START_PROJECT` guard in `ProjectWorkflowOutboxService`.
   - Before calling `temporalWorkflowGateway.startProjectWorkflow()`, load project by id.
   - If project is missing, mark outbox `DEAD_LETTERED` with `project not found`.
   - If project status is `CANCELLED`, mark outbox `DEAD_LETTERED` or `DISPATCHED_SKIPPED` if a new status is introduced.
   - Prefer not to add another status unless operationally needed; `DEAD_LETTERED` with clear reason is acceptable for now.
2. Consider a helper method.
   - Suggested name: `shouldStartProjectWorkflow(Project project)`.
   - This should be intentionally narrow: `project.getStatus() == CREATED`.
3. Add cancellation-side optional cleanup.
   - Optional repository method:
     - find pending/failed `START_PROJECT` rows by project id.
   - Mark them terminal during cancel.
   - This is useful, but the dispatch-time guard is still required because cancellation and dispatch can race.
4. Add tests.
   - `startProject_shouldDeadLetterWhenProjectCancelled`.
   - `startProject_shouldDeadLetterWhenProjectMissing`.
   - `cancelProject_shouldNotRequireWorkflowRunId`.
   - race-oriented test: row becomes eligible after project is already cancelled.

### Files

- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/repository/ProjectWorkflowOutboxRepository.java`
- `api-server/src/main/java/com/java/bukae/project/service/ProjectService.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`
- `api-server/src/test/java/com/java/bukae/project/service/ProjectServiceTest.java`

### Acceptance Criteria

- Cancelled projects cannot start a workflow from outbox retry.
- Temporal gateway is not called for cancelled/missing project start rows.
- Outbox row contains an operator-readable reason.

## Phase 3 - Preserve Temporal Run Id on Already-Started Retry

### Goal

Avoid erasing `activeRunId` when Temporal reports that the deterministic workflow id already exists.

### Current Risk

`TemporalWorkflowGatewayImpl.startProjectWorkflow()` catches `WorkflowExecutionAlreadyStarted` and returns `ProjectWorkflowStartResult.started(workflowId, null)`. `ProjectWorkflowOutboxService.markWorkflowStarted()` writes `result.runId()` directly, which can replace an existing run id with null.

### Target Behavior

- `activeWorkflowId` is always deterministic and safe to rewrite.
- `activeRunId` is updated only when a non-blank run id is available.
- If the gateway cannot resolve the existing run id, existing DB value is preserved.

### Implementation Steps

1. Update `markWorkflowStarted()`.
   - If `result.runId()` is null/blank, call a project method that updates only workflow id, or preserve existing run id.
2. Add a domain method if needed.
   - Suggested: `project.updateWorkflowBindingPreservingRunId(workflowId)`.
   - Or make `updateWorkflowBinding(workflowId, runId)` preserve when `runId == null`.
   - Be careful: preserving null on initial creation is acceptable, but overwriting a non-null run id with null is not.
3. Optionally improve gateway.
   - If Temporal SDK can retrieve existing execution run id cheaply and safely, use it.
   - If not, DB preservation is enough for this phase.
4. Add tests.
   - existing project has `activeRunId`, gateway returns null, value remains.
   - new project has null run id, gateway returns null, value remains null.
   - gateway returns run id, value updates.

### Files

- `api-server/src/main/java/com/java/bukae/project/entity/Project.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowGatewayImpl.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`

### Acceptance Criteria

- Retrying an already-started workflow does not erase `activeRunId`.
- Tests cover null and non-null run id paths.

## Phase 4 - Callback Idempotency Hardening

### Goal

Make worker-to-Spring callbacks idempotent using durable callback identity, not mutable project state.

### Current Risk

`ProjectRuntimeInternalService` duplicate guards inspect the current project/projection status. If a retry arrives after the project has advanced, the same callback can be treated as fresh:

- benchmark completion can create another `BenchmarkAnalysis`;
- planning result can overwrite latest brief/planning state;
- failure callback can re-mark a later project state as failed;
- generation completion can create duplicate artifacts if artifact identity is not enforced.

### Target Behavior

Each callback category has a durable idempotency key:

- benchmark completion:
  - key from `projectId + benchmarkSubmissionId + analysisVersion` or a worker-provided callback id.
- planning result:
  - key from `projectId + planningSessionId + planningMode + workflowRunId + resultVersion`.
- generation completion:
  - key from `projectId + generationRequestId + artifactVersion`.
- failure record:
  - key from `projectId + source + signalName + operationName + workflowRunId + failureCategory + occurredAt`.

If the AI worker can provide an explicit `idempotencyKey`, prefer that over derived keys.

### Implementation Options

Option A: reuse `ProjectEvent` as idempotency ledger.

- Add deterministic payload field such as `idempotencyKey`.
- Add repository lookup by event type and payload key.
- Not ideal because JSON search is DB-specific and awkward with JPA.

Option B: add a dedicated runtime callback ledger.

- Entity: `ProjectRuntimeCallbackReceipt`.
- Columns:
  - `receipt_id uuid`
  - `project_id uuid`
  - `callback_type varchar`
  - `idempotency_key varchar unique`
  - `workflow_id varchar`
  - `workflow_run_id varchar`
  - `received_at timestamp`
  - `status varchar`
  - `payload_digest varchar`
- This is cleaner and easier to operate.

Preferred: Option B.

### Implementation Steps

1. Add request DTO field if worker contract can change.
   - `idempotencyKey`
   - `workflowId`
   - `workflowRunId`
   - Keep all fields optional for backward compatibility.
2. Add fallback key derivation.
   - If explicit key is missing, derive from stable existing request fields.
3. Add callback receipt entity/repository.
   - Unique constraint on `idempotency_key`.
4. At callback entry:
   - begin transaction;
   - attempt to insert receipt;
   - if duplicate key, log and return success without reapplying side effects;
   - otherwise process callback normally.
5. Keep current duplicate guards as secondary defense during transition.
6. Add tests.
   - duplicate benchmark completion returns without second analysis insert.
   - duplicate planning result does not create a new brief/event.
   - duplicate failure record does not rewrite later state.
   - duplicate generation completion does not duplicate artifacts.

### Files

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/main/java/com/java/bukae/project/dto/internal/request/*`
- `api-server/src/main/java/com/java/bukae/project/entity/ProjectRuntimeCallbackReceipt.java`
- `api-server/src/main/java/com/java/bukae/project/repository/ProjectRuntimeCallbackReceiptRepository.java`
- `api-server/src/test/java/com/java/bukae/project/runtime/ProjectRuntimeInternalServiceTest.java`
- `docs/harness/runtime-contract.md`
- `docs/harness/frontend-dto-alignment.md` only if frontend-visible behavior changes. Expected: no frontend change.

### Acceptance Criteria

- Duplicate callbacks with the same key are acknowledged but do not repeat side effects.
- Late duplicate callbacks cannot regress a project after it moves to a later state.
- Contract docs state how idempotency keys are generated.

## Phase 5 - Slack Alert Payload Safety

### Goal

Prevent sensitive request data from leaving the system through Slack.

### Current Risk

`GlobalExceptionHandler` includes `Request Payload` in Slack context for business exceptions. The current regex redaction covers only a limited set of JSON field names and does not fully handle nested payloads, alternate secret names, or non-JSON bodies.

### Target Behavior

- Production Slack alerts are metadata-only by default.
- Request body snippets are disabled unless explicitly enabled.
- If enabled, snippets go through a centralized scrubber with conservative masking.
- The scrubber should prefer hiding too much over leaking too much.

### Implementation Steps

1. Add config:
   - `app.alert.include-request-payload=${APP_ALERT_INCLUDE_REQUEST_PAYLOAD:false}`
   - keep false in `application-prod.properties`.
2. Update `GlobalExceptionHandler`.
   - If payload alerting is disabled, set `Request Payload` to `(disabled)`.
   - If enabled, call a central scrubber.
3. Add a scrubber utility.
   - Suggested class: `SensitiveValueSanitizer`.
   - Mask common keys:
     - `password`
     - `passwd`
     - `pwd`
     - `token`
     - `accessToken`
     - `refreshToken`
     - `authorization`
     - `secret`
     - `clientSecret`
     - `apiKey`
     - `serviceRoleKey`
     - `supabaseKey`
     - `cookie`
     - `setCookie`
   - For non-JSON payload, either omit or truncate without sending actual content.
4. Keep Slack context useful.
   - Include trace id, user, API, status, error code, client IP.
   - Do not include raw query string if it may contain tokens; sanitize it.
5. Add tests.
   - prod default disables body.
   - enabled body masks `clientSecret`.
   - enabled body masks nested token fields.
   - query string token is masked.

### Files

- `api-server/src/main/java/com/java/bukae/exception/GlobalExceptionHandler.java`
- `api-server/src/main/java/com/java/bukae/common/security/SensitiveValueSanitizer.java`
- `api-server/src/main/resources/application.properties`
- `api-server/src/main/resources/application-prod.properties`
- `api-server/src/test/java/com/java/bukae/exception/GlobalExceptionHandlerTest.java`

### Acceptance Criteria

- No request body is sent to Slack by default in production.
- Sensitive fields are masked when payload snippets are explicitly enabled.
- Tests prove at least one field outside the old regex, such as `clientSecret`, is masked.

## Phase 6 - Deployment Rollback and Health Probe Fixes

### Goal

Make deployment health checks reliable and define rollback limits clearly.

### Current Risks

1. Rollback starts the old image with the newly generated env file.
   - Good enough for bad image rollback.
   - Not good enough for bad env/secret rollback.
2. Health probe uses host `wget`.
   - Minimal EC2 images may not have it.

### Target Behavior

- Health gate does not depend on optional host packages.
- Rollback behavior explicitly covers image rollback.
- Env rollback is either implemented or explicitly documented as unsupported.

### Implementation Steps

1. Prefer Docker health for deployment gate.
   - Use:
     - `docker inspect --format='{{if .State.Health}}{{.State.Health.Status}}{{else}}{{.State.Status}}{{end}}'`
   - Keep HTTP fallback only if `curl` or `wget` exists.
2. Add host tool preflight.
   - Detect `curl` first, then `wget`.
   - If neither exists, skip HTTP fallback and rely on Docker health.
3. Capture old container env.
   - `sudo docker inspect --format '{{range .Config.Env}}{{println .}}{{end}}' bukae-api-server > /tmp/bukae-api-old.env`
   - This is not identical to original env file formatting, but Docker `--env-file` accepts `KEY=VALUE`.
4. Rollback choice:
   - If old image exists and old env snapshot exists, rollback using old env.
   - If old env snapshot is missing, rollback using new env but log the limitation clearly.
5. Clean up secrets.
   - Set restrictive file permissions:
     - `sudo chmod 600 /tmp/bukae-api.env`
     - `sudo chmod 600 /tmp/bukae-api-old.env`
   - Consider removing env files after successful deploy if operationally acceptable.
6. Add CI syntax validation.
   - Keep YAML parser check if available.
   - Continue `docker compose config --quiet`.

### Files

- `.github/workflows/deploy-api.yml`
- `README.md` deployment notes if needed.

### Acceptance Criteria

- Deploy health does not fail solely because host `wget` is absent.
- Failed new image deploy attempts old image rollback.
- Rollback logs whether it used old env or new env.
- Env files are not world-readable.

## Phase 7 - JWT Entry Point Error Mapping

### Goal

Remove message-string parsing from expired-token detection.

### Current Risk

`JwtAuthenticationEntryPoint.isExpiredBearer()` checks if `authException.getMessage()` contains `expired`. This is brittle because it depends on Spring Security's exception message wording.

### Target Behavior

- Expired JWT maps to `TOKEN_EXPIRED`.
- Invalid/missing bearer token maps to `LOGIN_REQUIRED`.
- Mapping uses structured exception/error data where possible.

### Implementation Steps

1. Inspect actual exception types from Spring Resource Server.
   - Likely `InvalidBearerTokenException`.
   - Underlying cause may contain `JwtValidationException`.
2. Implement structured detection.
   - If exception or cause exposes OAuth2 error code/description, prefer code.
   - If cause is `JwtValidationException`, inspect validation errors.
   - Keep message fallback only as last resort.
3. Add tests.
   - expired resource server exception maps to `TOKEN_EXPIRED`.
   - malformed token maps to `LOGIN_REQUIRED`.
   - missing token maps to `LOGIN_REQUIRED`.

### Files

- `api-server/src/main/java/com/java/bukae/security/jwt/JwtAuthenticationEntryPoint.java`
- `api-server/src/test/java/com/java/bukae/security/jwt/JwtAuthenticationEntryPointTest.java`

### Acceptance Criteria

- Test suite proves expired token mapping without relying on literal `"expired"` in message text.
- Public error response shape remains unchanged.

## Phase 8 - Schema Policy Documentation

### Goal

Make the current Hibernate `update` strategy explicit as a pre-production concession, not a production migration standard.

### Current State

The project currently assumes:

- Supabase database is new/disposable.
- Existing data can be dropped.
- Flyway migrations were deleted.
- Hibernate `ddl-auto=update` is used for convenience.

This is acceptable for the current stage because the user explicitly stated data loss is acceptable. It is not acceptable as a long-term production data strategy.

### Target Documentation

Document the boundary:

- Pre-prod:
  - `ddl-auto=update` allowed.
  - DB can be recreated.
  - No migration compatibility guarantee.
- Production data preservation:
  - switch to `ddl-auto=validate`;
  - reintroduce versioned migrations or controlled SQL migration step;
  - add migration smoke test;
  - require backup before deploy.

### Implementation Steps

1. Update active production-readiness docs.
2. Update README deployment/database section.
3. Add a deployment checklist.
   - Confirm whether DB is disposable.
   - Confirm `SPRING_JPA_HIBERNATE_DDL_AUTO`.
   - Confirm backup policy before switching to persistent production data.
4. Optional startup validator.
   - In `prod`, if `ddl-auto=update`, log a warning unless `APP_SCHEMA_STRATEGY_ACK=preprod-update` is set.
   - Do not fail startup yet unless the user decides to enforce it.

### Files

- `docs/plans/active/2026-05-14-spring-production-readiness-followup.md`
- `README.md`
- optionally `api-server/src/main/java/com/java/bukae/config/ProductionSecurityConfigValidator.java`

### Acceptance Criteria

- Anyone reading the repo can tell that Hibernate `update` is temporary.
- No one mistakes current schema strategy for a production migration standard.

## Phase 9 - Verification Plan

### Required Local Verification

Run after implementation:

```bash
cd api-server
./gradlew --no-daemon test
./gradlew --no-daemon postgresTest
./gradlew --no-daemon bootJar
```

Then from repository root:

```bash
python3 scripts/check_agent_docs.py
python3 scripts/check_project_contracts.py
docker compose config --quiet
git diff --check
```

### Required Targeted Tests

Add or update tests for these exact cases:

- outbox skips `DISPATCHING`;
- stale `DISPATCHING` recovers then dispatches;
- cancelled project start row does not call Temporal;
- already-started retry does not erase run id;
- duplicate runtime callback does not repeat side effects;
- Slack alert does not include request payload by default;
- Slack scrubber masks `clientSecret`;
- deploy workflow syntax remains valid;
- JWT expired token maps to `TOKEN_EXPIRED`.

### Manual/Operational Verification

First deploy after these changes must watch:

- GitHub Actions test job;
- Docker image build;
- SSM command output;
- container health status;
- `docker logs -f -n 300 bukae-api-server`;
- one OAuth login/refresh cycle;
- one project creation + benchmark submit path;
- one cancellation during early project lifecycle.

## Frontend Impact

Expected frontend impact: none.

Current public response shapes should remain stable. The only behavior the frontend should already tolerate:

- `ProjectDetailResponse.activeRunId` can be `null` immediately after project creation because workflow start is async/outbox-backed.

No frontend code should be edited as part of this plan.

## Completion Criteria

This plan can move to `docs/plans/completed/` when:

- P0 and P1 phases are implemented.
- Required verification commands pass.
- Active docs are updated with final evidence.
- Any remaining P2 items are either completed or moved into a smaller follow-up plan.
- The final report explicitly states:
  - tests run,
  - unresolved risks,
  - frontend impact,
  - deployment watchpoints.
