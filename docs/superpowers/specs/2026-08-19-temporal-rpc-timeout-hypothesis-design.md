# Temporal GetSystemInfo Timeout Hypothesis Design

**Date:** 2026-08-19
**Status:** Approved design; documentation-only decision record
**Owner:** Backend Lead
**Base:** `origin/main` `5a2ee7af55a44425eee90eb1c06ce280af1d7fef`

This document defines the smallest hypothesis test for the production
`POLL_QUERY_FAILED` incident. Writing this document does not modify product
code, tests, workflows, branches, images, or production state.

## 1. Brainstorming question

Can the Backend readiness probe's five-second `GetSystemInfo` deadline be too
short for the production Temporal frontend during startup, while worker
startup and API liveness succeed?

The candidate evidence is consistent with this hypothesis but does not prove
it: worker startup completed, liveness passed, readiness repeatedly emitted
`POLL_QUERY_FAILED`, and the Java path returns before queue probes when
`getSystemInfo` throws. The SSM `backendWorkerStarted=false` value is not
authoritative because the shell parser emits synthetic fallback fields.

## 2. Evidence and current contract

At the frozen base, `TemporalRuntimeDiagnostics.refreshDispatchReadiness()`:

- calls `getSystemInfo` at `TemporalRuntimeDiagnostics.java:162-164` with a
  five-second deadline;
- records `POLL_QUERY_FAILED` and returns at `:166-175` on any runtime failure;
- only then performs the three `DescribeTaskQueue` calls at `:178-199`;
- uses a separate five-second deadline at `:256-263` for each queue query.

The existing focused test already covers the failure boundary with a thrown
`getSystemInfo` call and asserts `POLL_QUERY_FAILED`, blocked system-info
status, and unattempted queue observations. The Spring context event test
already covers actual event delivery and must remain unchanged.

## 3. Decision

For one diagnostic candidate, change only the `GetSystemInfo` deadline from
`5` to `15` seconds. Keep the `DescribeTaskQueue` deadline at five seconds.

The future implementation boundary is exactly one product file:

`api-server/src/main/java/com/java/bukae/project/workflow/TemporalRuntimeDiagnostics.java`

The expected source diff is one token (`5` → `15`) on the
`getSystemInfo` call. No new retry, asynchronous behavior, fallback, or
logging semantics is introduced.

## 4. Invariants and exclusions

- `TEMPORAL_TARGET_HOST`, `APP_TEMPORAL_TARGET`, `default` namespace, host
  networking, TLS/channel construction, and all queue names remain unchanged.
- `DescribeTaskQueue` remains five seconds and still requires the existing
  three queue/poller/freshness contract.
- Readiness remains fail-closed; `POLL_QUERY_FAILED`, `BLOCKED`, SSM 120-second
  budget, and rollback behavior are unchanged.
- SSM/GitHub 300-second polling, Dockerfile, Docker image, AI, Frontend, DB,
  workflow names, and production settings are excluded.
- Existing focused tests and production Loki evidence are retained; no test
  is weakened or replaced with a mock-only success assertion.

## 5. Verification and discriminator

From a new clean isolated worktree and direct-child branch based on the frozen
base above, run the existing focused test without changing it:

```bash
cd api-server
./gradlew test --tests com.java.bukae.project.workflow.TemporalRuntimeDiagnosticsTest --no-daemon
```

Expected result: the existing diagnostics tests pass, including the
`POLL_QUERY_FAILED` and Spring event-delivery cases. Then run:

```bash
git diff --check
git diff -- api-server/src/main/java/com/java/bukae/project/workflow/TemporalRuntimeDiagnostics.java
```

Expected diff: only the `getSystemInfo` deadline changes from 5 to 15; the
`describeTaskQueue` deadline remains 5 and no other file changes.

The diagnostic outcome is binary: if the same production readiness failure
persists with `GetSystemInfo` allowed 15 seconds, the timeout-length
hypothesis is rejected. No second speculative code change or deployment is
part of this design.

## 6. Future execution boundary

Implementation, commit, push, PR, merge, deployment, and production evidence
collection require a later explicit execution approval. Execution must start
from the exact fresh `origin/main` SHA above in a new isolated worktree and
produce one direct-child commit containing only the one Java file. If the
remote base, file scope, deadline semantics, or readiness contract changes,
stop and refresh this design before proceeding.

## 7. Self-review

- The hypothesis changes only the first RPC timeout that gates all queue
  probes.
- The queue deadline and all readiness/rollback semantics remain untouched.
- Existing tests retain both the real Spring event wiring check and the
  failure-boundary assertion.
- A persistent failure after 15 seconds is explicitly a rejection of this
  hypothesis, not permission for an additional fix.
