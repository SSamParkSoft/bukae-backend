# Backend Independent PR Pre-Deploy Readiness Design

**Date:** 2026-08-19  
**Status:** Approved design; documentation-only decision record  
**Owner:** Backend Lead  
**Scope:** Independent pull-request check; no API CI or Deploy API workflow change

## 1. Decision

Add one independent workflow at
`.github/workflows/pre-deploy-readiness.yml`. It runs on `pull_request` and
appears as a dedicated PR check before merge. It is not a job inside
`.github/workflows/deploy-api.yml`.

The existing `.github/workflows/ci-api.yml` and
`.github/workflows/deploy-api.yml` are not modified. No deploy, artifact
publish, Docker build, database smoke test, AWS, SSM, or production call is
made by the new workflow.

## 2. Focused checks

The job performs only these checks after checkout and Java 21 setup:

1. Actual Spring context event delivery:

   ```text
   cd api-server
   ./gradlew --no-daemon test --tests 'com.java.bukae.project.workflow.TemporalRuntimeDiagnosticsTest.springApplicationEventDeliveryRefreshesReadinessAfterWorkerStart'
   ```

   The test must create a real Spring application context, obtain the actual
   `ApplicationEventPublisher`, publish the worker-start event through the
   startup path, and assert that `TemporalRuntimeDiagnostics` is registered as
   an application listener and that readiness changes only after the worker is
   started. A direct call to `refreshAfterWorkerStarted` is not sufficient
   evidence.

2. SSM readiness contract:

   ```text
   bash scripts/check_deploy_api_workflow.sh
   ```

   This is a local/static contract check only. It must continue to validate
   the emitted deployment command and the existing readiness fixtures,
   including Actuator V3 wrapper/nested details, all required queue fields and
   three queue names, strict wrapper+nested `UP`, HTTP status/body separation,
   503 body preservation, fail-closed schema handling, the hard 120000 ms
   budget, bounded request/sleep conversion, retry/timeout markers, and
   rollback markers. It must not call AWS, SSM, Docker, Temporal, or a
   production endpoint.

The job must not run full Gradle tests, `postgresTest`, `bootJar`, Docker
Buildx, image publish, AWS credential configuration, or SSM commands.

## 3. Independent PR check and failure semantics

The workflow graph is:

```text
pull_request ───► pre-deploy-readiness workflow ───► PR check result
                   ├─ Spring context event delivery
                   └─ SSM readiness contract
```

The workflow has no `needs` dependency on `ci-api.yml` and does not modify its
jobs. A failure or cancellation is visible directly on the PR and must block
merge through the repository's required-status-check configuration. The
Deploy API workflow remains unchanged and is reachable only through the
existing post-merge/manual release path.

Branch protection must designate the exact independent workflow check name as a
required status check before this design is relied on for merge protection.
That repository-settings change is a separate approved operation and is not
performed by this design or its later workflow implementation.

## 4. Exact change boundary for later implementation

The later implementation may change only:

- `.github/workflows/pre-deploy-readiness.yml`: add the independent
  `pull_request` workflow and its focused job.
- The already-scoped event-wiring focused test file, only if needed to retain
  the exact context test above.

No change is authorized here to product runtime code,
`.github/workflows/ci-api.yml`, `.github/workflows/deploy-api.yml`,
database/schema, Dockerfile/image dependencies, scripts' readiness semantics,
queue names, workflow names, marker schema, timeout/rollback policy, AI,
Frontend, AWS, SSM, repository settings, or production state. The currently
preserved uncommitted event-wiring changes are not edited, committed, pushed,
or deployed by this design task.

## 5. Acceptance evidence

Before a PR can merge, the PR must show:

- the independent `pre-deploy-readiness` workflow check as PASS for the exact
  Spring context test;
- the same check as PASS for `check_deploy_api_workflow.sh`;
- the repository required-check configuration enforcing that check.

No green PR check is deployment evidence by itself. The existing Deploy API
workflow remains responsible for Docker health, API liveness, reference
readiness, SSM result, and existing rollback evidence after merge.

## 6. Self-review

- The new check is a separate `pull_request` workflow and is visible on the PR.
- Existing API CI is untouched.
- Existing Deploy API workflow is untouched.
- The pre-deploy job has no full suite, database, Docker build, publish, AWS,
  SSM, or production activity.
- The context test proves publisher-to-listener delivery rather than directly
  invoking the listener method.
- The existing SSM contract checker remains the single local source for the
  readiness parser/gate/rollback contract; no duplicate readiness semantics
  are introduced.
- Branch protection required-check configuration is explicitly identified but
  not changed.
- This document contains no product implementation or release authorization.
