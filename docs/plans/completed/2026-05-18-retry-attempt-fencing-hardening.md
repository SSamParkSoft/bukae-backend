# 2026-05-18 Retry Attempt Fencing and Failure Contract Hardening Plan

## Status

- State: Implemented and verified locally
- Owner: backend / AI worker / Temporal workflow
- Scope:
  - planning retry attempt identity
  - generation retry stale callback fencing
  - failure idempotency for real retry attempts
  - outbox dead-letter failure surfacing isolation
  - `bukae-ai` failure classification for real runtime exceptions
  - Temporal retry policy wording and behavior alignment
- Non-goal:
  - `bukae_client` frontend source modification
  - low-quality fallback success for LLM output
  - Redis, queue, lock server, or new external infrastructure
  - broad project lifecycle redesign outside retry/failure correctness

## Background

`2026-05-18-ai-failure-retry-contract-hardening.md` implemented the first retry/failure surface contract:

- PT1 failures are surfaced as planning failures.
- retryable workflow failures are persisted instead of always killing the workflow.
- Spring exposes planning retry.
- generation can be re-entered from a retryable generation failure.
- outbox max-attempt dead-letter can surface a project failure.
- failure idempotency no longer depends on volatile `occurredAt`.

The direction is correct, but follow-up review found logical gaps around attempt identity and stale callbacks.

The key production risk is this:

```text
Attempt A fails
→ user presses retry
→ Attempt B starts
→ Attempt A later returns success/failure/dead-letter
→ stale Attempt A overwrites Attempt B state
```

This plan closes that gap.

## Review Findings To Fix

### F1. Generation retry is not fenced against stale completions

Current risk:

- `ProjectGenerationService` allows a retry from `FAILED + GENERATION + retryable generation failure`.
- The retry creates a new `GenerationRequest`.
- `ProjectRuntimeInternalService.completeGeneration()` accepts any callback for the given `generationRequestId` as long as the request exists.
- It does not verify that the callback request is still the active generation request for the project.

Failure mode:

```text
GenerationRequest A starts
GenerationRequest A fails and marks project FAILED
User starts GenerationRequest B
GenerationRequest A later completes from a slow worker retry or duplicated callback
completeGeneration(A) updates GenerationView and project to COMPLETED
GenerationRequest B is effectively clobbered
```

Target:

- A generation completion must be accepted only if the request id matches the currently active generation view/request for the project.
- Stale completions must be ignored idempotently, not treated as project failures.

### F2. Planning retry does not have a persisted active attempt identity

Current risk:

- `retryPlanning()` adds `__retryAttemptId` into the outgoing intake payload.
- The backend persistence callback DTO does not include an attempt id.
- `upsertPlanningResult()` correlates by `planningSessionId`.
- retry currently reuses the same `PlanningSession`.

Failure mode:

```text
PT1 attempt A fails
User presses planning retry
PT1 attempt B starts with same PlanningSession
Attempt A returns late
upsertPlanningResult(A) is accepted because planningSessionId still matches
Attempt A overwrites the new retry state
```

Target:

- Planning PT1 retry must create or persist a distinct active attempt identity.
- Planning success/failure callbacks must carry the attempt id.
- Backend must accept only the current active planning attempt.

### F3. PT1 retryable classification and workflow signal policy are not aligned

Current risk:

- `bukae-ai` classifies `planning_pt1_failed` as retryable.
- The workflow still treats PT1 exception classes as non-retryable at the Temporal activity retry policy layer.
- The workflow state moves to `PLANNING` before PT1 activity completes.
- Normal `submitIntake` is intended for the `INTAKE_FORM` step, so a retry signal can be rejected if it is handled as a second normal intake submission.

Target:

- Define retryable as either:
  - frontend/user retry only, or
  - Temporal automatic retry plus frontend retry.
- Add an explicit planning retry signal path if normal `submitIntake` cannot safely represent retry.
- Ensure user-visible `retryable=true` always has a backend/workflow path that can actually run.

### F4. Failure idempotency can swallow a real retry failure

Current risk:

- `ProjectRuntimeInternalService.failureIdempotencyKey()` now uses source, signal, operation, category, request ids, and `errorMessage` hash.
- For planning failures, the AI failure payload often has no `planningSessionId`.
- If retry produces the same error text, the failure callback can be treated as duplicate.

Failure mode:

```text
PT1 attempt A fails with "omitted target slots"
Failure is recorded
User retries
PT1 attempt B fails with the same message
recordProjectFailure(B) reuses the same idempotency key
Backend drops it as duplicate
failureOccurredAt and retry surface do not refresh
```

Target:

- A replay of the same callback must dedupe.
- A new retry attempt with the same error message must not dedupe.
- The idempotency key must include a stable attempt id when available.

### F5. Outbox dead-letter surfacing is transactionally coupled to outbox state

Current risk:

- `ProjectWorkflowOutboxService.markFailed()` marks an outbox row as dead-lettered.
- It then calls `recordProjectFailure()` in the same transaction path.
- If failure surfacing throws, the dead-letter status update can roll back.

Failure mode:

```text
Outbox dispatch reaches max attempts
markFailed() attempts DEAD_LETTERED
recordProjectFailure() throws
transaction rolls back
outbox row remains retryable
scheduler repeats a terminal failure
```

Target:

- Outbox terminal state must be durable even if user-visible failure surfacing fails.
- Failure surfacing should run after commit or in a protected separate transaction.

### F6. AI failure taxonomy does not cover real structured-output exception classes

Current risk:

- New taxonomy includes `llm_structured_output_failed`.
- Tests use synthetic strings.
- Real worker exceptions include:
  - `json.JSONDecodeError`
  - `GeminiDirectAnalysisResponseError`
  - `GeminiFrontendAnalysisNormalizationError`
  - prompt/normalizer errors whose messages do not contain the synthetic keywords.

Target:

- The classifier must be tested against real exception classes.
- Runtime structured-output failures must land in retryable, product-meaningful categories.

## Target Invariants

### I1. Active attempt fencing

Every asynchronous success/failure callback that mutates project state must satisfy:

```text
callback.projectId == project.projectId
callback.stage == current stage
callback.attemptId/requestId == currently active attempt/request id
```

If the callback is stale:

- do not mutate project status
- do not overwrite view rows
- do not mark a newer attempt failed
- log at info/debug with stale callback details
- optionally persist an internal callback receipt for idempotency

### I2. Retry means a new attempt

When a user retry starts:

- old failure surface is cleared
- new attempt identity is created
- polling resumes against the new attempt state
- stale callbacks from older attempts are ignored

### I3. Failure idempotency separates replay from retry

Idempotency must dedupe:

```text
same callback delivered twice
same attempt id
same source
same operation
same category
same request id
```

Idempotency must not dedupe:

```text
new retry attempt
same error message
same project
same source
same operation
```

### I4. User retry contract must map to real workflow behavior

If a failure is returned with:

```json
{
  "retryable": true
}
```

then one of the following must exist:

- an explicit backend retry endpoint that enqueues a valid workflow signal
- a safe re-entry API that creates a new request and signal
- an automatic Temporal retry policy that handles the failure before user intervention

No `retryable=true` category should be merely decorative.

## Data Model Plan

### Planning attempt identity

Preferred design:

- Add a persisted attempt id to planning state.
- Keep `planningSessionId` as the conversation/session id.
- Add `activeAttemptId` as the async execution fence.

Candidate fields:

- `planning_sessions.active_attempt_id`
- `planning_views.active_attempt_id`
- `planning_views.last_completed_attempt_id` if needed for diagnostics

Recommended minimum:

```text
planning_sessions.active_attempt_id uuid
planning_views.active_attempt_id uuid
```

Why not rely only on `planningSessionId`:

- PT1 retry may intentionally reuse the same session for UX continuity.
- Session identity and execution attempt identity are different concepts.

Expected entity updates:

- `PlanningSession`
  - add `activeAttemptId`
  - add method `startAttempt(UUID attemptId, PlanningStatus status, String mode, String summary)`
  - add method `isActiveAttempt(UUID attemptId)`
- `PlanningView`
  - add `activeAttemptId`
  - include it in `update()` and `updateFailure()`
  - expose getter for stale callback checks

### Generation active request fencing

Generation already has a natural attempt id:

```text
generationRequestId
```

No separate attempt id is required for generation.

Backend must enforce:

```text
GenerationView.generationRequestId == callback.generationRequestId
Project.status == GENERATION_IN_PROGRESS
Project.currentStep == GENERATION
GenerationRequest.status is not terminal for a stale abandoned request
```

If the project is already in a newer generation request:

- ignore stale completion
- do not update `GenerationView`
- do not update `ProjectView`
- do not mark project complete

### Failure attempt identity

Extend `ProjectFailureRecordRequest` with:

```java
UUID attemptId
```

Meaning:

- planning: PT1/PT2 execution attempt id
- generation: optional alias of `generationRequestId`; do not duplicate if not needed
- benchmark: optional source materialization/analysis attempt id for future use

For this plan:

- planning failures must pass `attemptId`
- generation failures continue to pass `generationRequestId`
- outbox failures should include the outbox id or dedupe key as infrastructure attempt identity if no domain attempt exists

## Backend Implementation Plan

### Phase B1. Add planning attempt fields and methods

Files:

- `api-server/src/main/java/com/java/bukae/project/entity/PlanningSession.java`
- `api-server/src/main/java/com/java/bukae/project/entity/PlanningView.java`
- persistence smoke tests if table shape is asserted

Tasks:

1. Add `activeAttemptId` UUID field to `PlanningSession`.
2. Add `activeAttemptId` UUID field to `PlanningView`.
3. Update static `PlanningSession.create()` to initialize `activeAttemptId`.
4. Add a method to start a new attempt on an existing session.
5. Update `PlanningView.update()` to store active attempt id.
6. Update `PlanningView.updateFailure()` to store active attempt id.
7. Keep existing response DTOs stable unless frontend needs this field later.

DDL note:

- Current environment allows Hibernate update/create.
- No manual migration file is required unless the project later moves back to versioned migrations.

Acceptance:

- Existing planning creation tests still pass.
- Planning retry creates a different `activeAttemptId`.
- Planning session id may remain the same, but attempt id must change.

### Phase B2. Add planning attempt id to internal callback DTO

Files:

- `api-server/src/main/java/com/java/bukae/project/dto/internal/request/PlanningResultUpsertRequest.java`
- `api-server/src/main/java/com/java/bukae/project/dto/internal/request/ProjectFailureRecordRequest.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectTemporalActivitiesImpl.java`
- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`

Tasks:

1. Add `UUID attemptId` to `PlanningResultUpsertRequest`.
2. Add `UUID attemptId` to `ProjectFailureRecordRequest`.
3. Convert incoming internal payload field names:
   - `attemptId`
   - optionally accept `planningAttemptId` as alias if easier from AI.
4. In `upsertPlanningResult()`:
   - load project
   - load planning view/session
   - compare callback attempt id with active attempt id
   - ignore stale callback if mismatch
5. In `recordProjectFailure()` for planning:
   - compare failure attempt id with active attempt id if provided
   - ignore stale failure if mismatch
   - if no attempt id arrives during transition period, keep current behavior but log a warning

Acceptance:

- A stale planning result does not overwrite a newer retry.
- A stale planning failure does not mark a newer retry failed.
- Missing attempt id is visible in logs so contract drift can be caught.

### Phase B3. Fence generation completion and failure

Files:

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/test/java/com/java/bukae/project/runtime/ProjectRuntimeInternalServiceTest.java`
- `api-server/src/test/java/com/java/bukae/project/service/ProjectGenerationServiceTest.java`

Tasks:

1. Add helper:

```java
private boolean isActiveGenerationRequest(Project project, UUID generationRequestId)
```

2. In `completeGeneration()` before writing artifacts:
   - load `GenerationView`
   - require `generationView.generationRequestId == generationRequestId`
   - require project is still in generation-progress state
   - otherwise ignore as stale
3. In `recordProjectFailure()` for generation:
   - if request has `generationRequestId`
   - verify it matches current `GenerationView.generationRequestId`
   - ignore stale generation failure if mismatch
4. Ensure stale ignore is idempotent and does not throw to Temporal.

Acceptance:

- Old generation request completion after retry does not change project state.
- Old generation request failure after retry does not change project state.
- Current generation request completion still marks project completed.

### Phase B4. Fix failure idempotency for retry attempts

Files:

- `api-server/src/main/java/com/java/bukae/project/runtime/ProjectRuntimeInternalService.java`
- `api-server/src/main/java/com/java/bukae/project/dto/internal/request/ProjectFailureRecordRequest.java`
- `api-server/src/test/java/com/java/bukae/project/runtime/ProjectRuntimeInternalServiceTest.java`

Tasks:

1. Include `attemptId` in `failureIdempotencyKey()` when present.
2. Include `generationRequestId` for generation failures as today.
3. For outbox dead-letter failures, include outbox id/dedupe key when passed.
4. Do not reintroduce raw `occurredAt` as the primary dedupe value.
5. Add tests:
   - same attempt + same error dedupes
   - different attempt + same error does not dedupe
   - missing attempt id keeps backward compatibility

Acceptance:

- Real retry failures refresh the visible failure surface.
- Duplicate callback delivery does not create duplicate failure events.

### Phase B5. Isolate outbox dead-letter persistence from failure surfacing

Files:

- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`

Tasks:

1. Keep outbox `DEAD_LETTERED` state update independent and durable.
2. Move `recordDeadLetterFailure()` into one of:
   - after-commit synchronization, or
   - separate transaction with protected try/catch.
3. If failure surfacing fails:
   - log error with project id, outbox id, signal type
   - do not roll back outbox terminal state
4. Add a stale guard:
   - if the outbox belongs to an older generation request, do not mark current project failed
   - if the outbox belongs to an old planning attempt, do not mark current project failed

Acceptance:

- `markFailed()` still leaves outbox as `DEAD_LETTERED` even when failure surfacing throws.
- Stale dead-letter rows cannot overwrite active retry state.

### Phase B6. Tighten planning retry service guard

Files:

- `api-server/src/main/java/com/java/bukae/project/service/ProjectPlanningService.java`
- `api-server/src/main/java/com/java/bukae/project/controller/docs/ProjectPlanningControllerDocs.java`
- `api-server/src/test/java/com/java/bukae/project/service/ProjectPlanningServiceTest.java`

Tasks:

1. Require `PlanningView.failureSource == "planning"` for planning retry.
2. Restrict the first retry endpoint to PT1-compatible categories:
   - `planning_pt1_failed`
   - `llm_timeout`
   - `llm_rate_limited`
   - `llm_structured_output_failed`
   - selected LLM contract failures from PT1
3. If later PT2/finalize retry is needed, add separate retry action instead of rerunning PT1 through intake.
4. Document that this endpoint retries PT1/intake-derived planning question generation, not arbitrary planning messages.

Acceptance:

- Planning retry cannot be triggered from stale or wrong-source failure surfaces.
- PT2/finalize failures are not accidentally converted into PT1 restarts.

## AI Worker Implementation Plan

### Phase A1. Propagate planning attempt id in signal payloads

Files:

- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/persistence_payloads.py`
- `bukae-ai/src/platform/workflows/workflow_steps.py`
- relevant workflow signal payload handling tests

Tasks:

1. Read attempt id from the Spring signal payload.
2. Preserve it in workflow state for the active event.
3. Pass it to:
   - planning result persistence payload
   - planning failure persistence payload
4. Name the field consistently:
   - preferred: `attemptId`
   - accepted alias from existing payload: `__retryAttemptId`
5. Do not infer attempt identity from timestamps or error messages.

Acceptance:

- PT1 success payload includes `attemptId`.
- PT1 failure payload includes `attemptId`.
- Existing non-retry path also has an attempt id from backend.

### Phase A2. Align PT1 retry signal behavior

Files:

- `bukae-ai/src/platform/workflows/policies.py`
- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/workflow_steps.py`
- workflow policy tests

Tasks:

1. Decide final signal shape:
   - Option 1: allow `submitIntake` in `PLANNING` only when payload contains retry marker and attempt id.
   - Option 2: add explicit `retryPlanning` / `retryIntakePlanning` signal.
2. Preferred approach:
   - keep normal `submitIntake` strict
   - add explicit retry signal if workflow API churn is acceptable
   - otherwise permit `submitIntake` retry only with `__retryReason=planning_retry`
3. Ensure retry event does not reset benchmark/category state.
4. Ensure retry event re-runs only PT1 path, not the entire project creation path.

Acceptance:

- User planning retry signal is accepted after project is in `PLANNING`.
- A duplicate normal intake submit is still rejected.
- Retry path is covered by workflow unit tests.

### Phase A3. Classify real structured-output exceptions

Files:

- `bukae-ai/src/platform/workflows/failure_classification.py`
- `bukae-ai/tests/test_failure_classification.py`
- exception definition files only if useful for type names

Tasks:

1. Add real exception type checks:
   - `JSONDecodeError`
   - `GeminiDirectAnalysisResponseError`
   - `GeminiFrontendAnalysisNormalizationError`
   - `GenerationGuideLLMError`
2. Split categories carefully:
   - benchmark analysis schema/normalization failure should not be labeled planning
   - generation guide contract failure should remain generation-specific
   - generic Gemini JSON parse should be `llm_structured_output_failed`
3. Keep missing prompt registration non-retryable.
4. Add tests using actual exception classes, not just synthetic strings.

Acceptance:

- Real JSON decode and Gemini normalizer failures land in deterministic categories.
- Unknown failure count should decrease in monitoring.

### Phase A4. Clarify Temporal auto-retry vs user retry

Files:

- `bukae-ai/src/platform/workflows/project_workflow.py`
- `bukae-ai/src/platform/workflows/failure_classification.py`
- `bukae-ai/docs/product/failure-surfaces.md`
- backend docs mirror if contract changes

Tasks:

1. Define two distinct concepts:
   - `activityRetryable`: Temporal can retry inside the same attempt.
   - `userRetryable`: frontend can offer retry after surfaced failure.
2. If code remains single-field for now, document that `retryable` is user retry.
3. Revisit `PLANNING_NON_RETRYABLE_ACTIVITY_ERRORS`:
   - keep PT1 contract failures non-retryable internally if prompt output is invalid and user retry should start a fresh attempt
   - allow provider timeout/rate-limit to auto-retry if safe
4. Add tests that make the chosen behavior explicit.

Acceptance:

- No ambiguity remains between product retry button and Temporal retry policy.
- Failure category table documents retry behavior accurately.

## Documentation Plan

Update after implementation:

- `bukae-backend/docs/product/failure-surfaces.md`
  - add attempt fencing rules
  - define stale callback behavior
  - clarify retry endpoint scope
- `bukae-backend/docs/product/frontend-api-contract.md`
  - clarify that frontend does not pass attempt id manually unless backend response exposes it later
  - clarify polling stops on failure and resumes after retry accept
- `bukae-backend/docs/architecture/workflow-lifecycle.md`
  - add retry attempt state transition
  - document stale callback ignore path
- `bukae-backend/docs/architecture/ai-backend-contracts.md`
  - add `attemptId` in internal callback contract
- `bukae-ai/docs/architecture/temporal-workflow-spec.md`
  - document retry signal behavior
- `bukae-ai/docs/product/failure-surfaces.md`
  - mirror failure taxonomy changes

## Test Plan

### Backend unit tests

Add or update:

- `ProjectPlanningServiceTest`
  - retry creates new attempt id
  - retry rejects wrong failure source
  - retry rejects non-PT1 failure category
- `ProjectRuntimeInternalServiceTest`
  - stale planning success ignored
  - stale planning failure ignored
  - current planning success accepted
  - current planning failure accepted
  - repeated same error on new attempt is not deduped
  - replayed same callback on same attempt is deduped
  - stale generation completion ignored
  - stale generation failure ignored
  - current generation completion accepted
- `ProjectWorkflowOutboxServiceTest`
  - dead-letter state persists if failure surfacing throws
  - stale dead-letter does not mark current retry failed

### Backend integration/smoke tests

Run:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew --no-daemon test
```

If Postgres-specific table shape is touched:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew --no-daemon postgresTest
```

Docs:

```bash
cd /Users/sehyeon/bukae/bukae-backend
python3 scripts/check_agent_docs.py
```

### AI worker tests

Add or update:

- `tests/test_failure_classification.py`
  - real `JSONDecodeError`
  - real `GeminiDirectAnalysisResponseError`
  - real `GeminiFrontendAnalysisNormalizationError`
  - generation guide contract error
- `tests/test_project_persistence_payloads.py`
  - failure payload includes `attemptId`
  - planning result payload includes `attemptId`
- `tests/test_project_workflow_policies.py`
  - retry signal accepted only in expected state
  - normal duplicate intake still rejected
- `tests/test_project_workflow_runtime.py`
  - retryable surfaced failure does not kill workflow if persistence succeeds
  - retry signal path invokes PT1 again with new attempt id

Run:

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python scripts/check_agent_docs.py
./venv/bin/python -m unittest tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies
./venv/bin/python -m unittest tests.test_llm_client tests.test_prompt_budgeting tests.test_benchmark_runtime tests.test_benchmark_engine_resolver tests.test_gemini_frontend_analysis_normalizer tests.test_planning_llm_engine tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies
```

### End-to-end validation

Minimum manual/runtime scenarios:

1. PT1 failure surfaced as planning failure.
2. User retry accepted after project is in `FAILED + PLANNING`.
3. Retry clears old failure and returns polling response.
4. A synthetic stale PT1 success/failure callback from the old attempt is ignored.
5. Generation failure surfaced as generation failure.
6. User starts generation retry.
7. A synthetic stale completion from old generation request is ignored.
8. Current generation request completion succeeds.
9. Outbox dead-letter marks outbox terminal even if failure surfacing is forced to throw.

## Rollout Plan

1. Implement backend attempt/fencing changes locally.
2. Implement AI attempt propagation and classifier tests locally.
3. Run backend and AI focused tests.
4. Run backend full tests.
5. Run AI broad workflow/runtime tests.
6. Update docs.
7. Commit and push both repos.
8. Deploy API server.
9. Pull `bukae-ai` on GPU server using the established git-based workflow.
10. Restart worker if needed.
11. Run one PT1 retry smoke and one generation retry smoke.
12. Confirm Grafana/log overview shows no unexpected `unknown` failure spike.

## Risk Controls

- Do not hide LLM output quality failures as success.
- Do not add keyword-based semantic fallback.
- Do not allow stale callbacks to throw fatal errors into Temporal if they are safely ignorable.
- Do not expose attempt id to frontend unless it becomes necessary for debugging.
- Do not store raw prompt/response body as part of this change.
- Keep retry attempt id internal and opaque.

## Done Criteria

This plan is complete when:

- planning retry has a persisted active attempt id
- planning result/failure callbacks are fenced by attempt id
- generation completion/failure callbacks are fenced by active generation request id
- failure idempotency dedupes replay but not real retry attempts
- outbox dead-letter state is durable even if failure surfacing fails
- real AI structured-output exceptions map to deterministic failure categories
- tests cover stale planning and generation callbacks
- docs describe the retry/failure contract without requiring frontend source changes

## Implementation Result

Implemented on 2026-05-18:

- Backend now creates an internal planning attempt id for initial PT1 workflow signals and for planning retry signals.
- `planning_sessions.active_attempt_id` and `planning_views.active_attempt_id` fence planning result/failure callbacks.
- Planning retry is limited to retryable PT1-compatible planning failures and clears the user-visible failure surface before re-dispatch.
- Planning result/failure internal callback DTOs accept `attemptId`.
- Generation completion/failure callbacks are ignored when they do not match the active generation request or current generation state.
- Failure idempotency includes attempt/request identity so replay is deduped without swallowing real retry attempts.
- Outbox dead-letter state is committed independently from user-visible failure surfacing.
- AI workflow payloads propagate planning `attemptId` into planning result and failure persistence.
- AI signal policy accepts `submitIntake` while in `PLANNING` only when it is an explicit planning retry payload.
- AI failure classification maps real structured-output and Gemini runtime exceptions to deterministic product categories.
- Public frontend contract remains unchanged; attempt id is internal and not exposed as a required frontend input.

Verification completed:

```bash
cd /Users/sehyeon/bukae/bukae-backend/api-server
./gradlew --no-daemon test
./gradlew --no-daemon postgresTest
```

```bash
cd /Users/sehyeon/bukae/bukae-backend
python3 scripts/check_agent_docs.py
git diff --check
```

```bash
cd /Users/sehyeon/bukae/bukae-ai
./venv/bin/python -m unittest tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_policies tests.test_project_workflow_runtime
./venv/bin/python -m unittest tests.test_llm_client tests.test_prompt_budgeting tests.test_benchmark_runtime tests.test_benchmark_engine_resolver tests.test_gemini_frontend_analysis_normalizer tests.test_planning_llm_engine tests.test_failure_classification tests.test_project_persistence_payloads tests.test_project_workflow_runtime tests.test_project_workflow_policies
./venv/bin/python scripts/check_agent_docs.py
git diff --check
```

## Open Decisions

1. Should planning retry reuse the existing `PlanningSession` with a new `activeAttemptId`, or create a new `PlanningSession` per retry?
   - Recommendation: reuse session, add active attempt id.
   - Reason: user-facing planning continuity remains intact while async execution is fenced.

2. Should normal `submitIntake` carry retry, or should there be a dedicated workflow signal?
   - Recommendation: dedicated retry signal if workflow contract churn is acceptable.
   - Conservative fallback: allow `submitIntake` in `PLANNING` only when explicit retry marker and attempt id are present.

3. Should `retryable` be split into `activityRetryable` and `userRetryable` in the API surface?
   - Recommendation: keep public `retryable` as user retry for now.
   - Internal docs/tests should clarify Temporal retry separately.
