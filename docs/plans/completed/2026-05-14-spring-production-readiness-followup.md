# 2026-05-14 Spring Production Readiness Follow-up

## Status

- State: Completed
- Owner: backend
- Scope: Spring API production-readiness follow-up after the 2026-05-14 hardening pass.
- Primary goal: close the remaining reliability, deployment, observability, test, and comment-quality gaps before treating the Spring API as production-grade.
- Non-goal: frontend code changes.
- Non-goal: reintroducing legacy worker, commerce, RabbitMQ, Coupang, or AliExpress runtime paths.

## Completion Summary

- Closed on 2026-05-16.
- Deployment health gate, workflow outbox recovery, project workflow start outbox, auth malformed-input handling, observability improvements, and Postgres smoke verification were implemented.
- Remaining risk items were either addressed by `2026-05-16-spring-risk-remediation-plan.md` or moved to long-term operational follow-up.

## Implementation Progress

- 2026-05-14: Phase 1 deploy safety advanced with `postgresTest` in CI/deploy and EC2 deploy health polling, log capture, and old-image rollback attempt.
- 2026-05-14: Phase 2 outbox recovery implemented with stale `DISPATCHING` lease recovery, max-attempt dead-lettering, and unit coverage.
- 2026-05-14: Phase 3 project workflow start moved from direct in-transaction Temporal start to deterministic workflow id + workflow outbox start dispatch.
- 2026-05-14: Phase 4 auth malformed-input hardening implemented for signed OAuth request cookies and JWT subject conversion.
- 2026-05-14: Phase 5 observability hardening advanced with trace-only MDC setup, authenticated-user MDC enrichment after bearer auth, bounded JSON request body caching, and Slack null-safe payload generation.
- 2026-05-14: Phase 6 Postgres smoke test now runs with the real PostgreSQL dialect while the shared `test` profile is active.
- Remaining: broaden negative MVC coverage, rename misleading controller slice tests, remove more tutorial-style comments, and consider replacing the hard-coded outbox batch size with a pageable/configured batch.

## Background

The Spring API already has a good baseline:

- Spring Boot 3.5.x and Java 21.
- Spring Security Resource Server JWT validation.
- OAuth2 login with HttpOnly refresh cookie.
- Opaque refresh-token rotation with server-side hash storage.
- Temporal project workflow integration.
- Durable workflow signal outbox for most post-project-create signals.
- Supabase PostgreSQL and Supabase Storage configuration.
- Docker runtime with non-root user, `dumb-init`, and healthcheck.
- Default unit test, Postgres/Testcontainers smoke test, bootJar, and contract checks currently pass.

The remaining work is not about adding product features. It is about making the implementation defendable as a production backend:

- release safety,
- workflow dispatch consistency,
- auth failure surfaces,
- observability correctness,
- schema-change governance,
- test reliability,
- comment hygiene.

## Current Verification Snapshot

Last verified locally on 2026-05-14:

```bash
cd api-server && ./gradlew --no-daemon test
cd api-server && ./gradlew --no-daemon postgresTest
cd api-server && ./gradlew --no-daemon bootJar
python3 scripts/check_agent_docs.py
python3 scripts/check_project_contracts.py
git diff --check
```

Observed result:

- All commands passed.
- `postgresTest` still prints noisy Hibernate schema-drop errors during Testcontainers shutdown even though the Gradle task succeeds.
- Gradle reports deprecation warnings that should be inspected before Gradle 9 migration.

## Risk Register

| Priority | Risk | Current Evidence | Target |
| --- | --- | --- | --- |
| P0 | Deploy can report success without app health. | `deploy-api.yml` checks SSM command status, not container health or `/actuator/health`. | Health-gated deploy with rollback or fail-fast evidence. |
| P0 | Workflow outbox row can stick in `DISPATCHING`. | Scheduler reads only `PENDING` and `FAILED`. Crash after `markDispatching()` can leave a row unprocessed. | Lease/timeout recovery for stale `DISPATCHING` rows. |
| P0 | Project workflow start is not covered by outbox. | `ProjectService.createProject()` calls Temporal start inside the DB transaction. | Workflow start must be after-commit or outbox-backed. |
| P1 | Auth parsing failures can become 500s. | OAuth2 auth-request cookie decode and JWT subject UUID conversion throw unchecked exceptions. | Bad auth input must become 401/OAuth failure, not 500. |
| P1 | Observability does not match comments/intent. | `RequestMdcFilter` writes `userEmail` after request handling; request payload snippet is unavailable without request caching. | Trace/user context must be available during request processing and alerts. |
| P1 | Postgres smoke test is not in CI/deploy gate. | `postgresTest` is a separate task and not called by workflows. | CI has a Docker-capable DB compatibility lane. |
| P1 | Schema strategy is implicit. | Flyway migrations are removed and Hibernate `update` is the live default. | Pre-prod policy documented; production migration switch criteria defined. |
| P2 | Test suite has shallow web negative paths. | Controller slices mostly test happy paths; rate-limit 429 path lacks dedicated test. | Add targeted negative cases for public API risk paths. |
| P2 | Comments are too dense and partly stale. | Several comments describe old behavior or restate code. | Comments explain invariants and tradeoffs only. |

## Design Principles

1. Keep current frontend API contracts stable.
2. Prefer explicit failure over hidden success.
3. Never dispatch external workflow side effects before local DB state is durable.
4. Treat Temporal signals and callbacks as at-least-once.
5. Treat auth parsing failures as expected hostile input.
6. Keep production observability accurate before adding more logs.
7. Keep comments tied to invariants, not tutorials.
8. Keep pre-prod schema convenience separate from production schema policy.

## Phase 1 - Deployment Health Gate and Rollback

### Goal

Make GitHub Actions deployment fail if the new API container does not actually become healthy.

### Current Problem

`deploy-api.yml`:

- pulls image,
- stops old container,
- removes old container,
- starts new container,
- prunes images,
- checks only SSM command execution status.

This proves the shell command ran. It does not prove the application is serving traffic.

### Implementation Plan

1. Capture the currently running image before stopping the old container.
   - `OLD_IMAGE=$(sudo docker inspect --format='{{.Config.Image}}' bukae-api-server 2>/dev/null || true)`
2. Start the new container with the existing env set.
3. Poll health after `docker run`.
   - Prefer Docker health status:
     - `sudo docker inspect --format='{{.State.Health.Status}}' bukae-api-server`
   - Also allow direct HTTP fallback:
     - `wget -qO- http://127.0.0.1:8080/actuator/health`
4. Wait for a bounded period.
   - Recommended: 60 to 90 seconds.
5. If health does not become `healthy` or `UP`:
   - print `docker logs --tail 300 bukae-api-server`,
   - remove failed container,
   - if `OLD_IMAGE` exists, restart old image with the same env,
   - fail the workflow.
6. On success:
   - print image tag and health summary,
   - prune images after health passes, not before.

### Files

- `.github/workflows/deploy-api.yml`
- optionally `README.md` deployment section if commands are documented there.

### Acceptance Criteria

- Deploy job fails when the new container starts but health never becomes healthy.
- Deploy job logs the failing container output.
- Previous image rollback is attempted when old image metadata exists.
- Healthy deploy still completes without requiring manual SSH.

### Verification

```bash
docker build -t bukae-api-server:local ./api-server
docker compose config --quiet
```

For CI logic, review generated SSM command string carefully because multiline JSON quoting is fragile.

## Phase 2 - Workflow Outbox Recovery Hardening

### Goal

Make the outbox robust to process crashes and Temporal transient failures.

### Current Problem

`ProjectWorkflowOutboxService` marks an item as `DISPATCHING`, dispatches the Temporal signal, then marks it `DISPATCHED`.

If the API process crashes after `DISPATCHING` but before `DISPATCHED` or `FAILED`, the row can stay stuck because scheduled dispatch only selects `PENDING` and `FAILED`.

### Target Behavior

- `PENDING`: ready to send.
- `FAILED`: retry after `nextAttemptAt`.
- `DISPATCHING`: treated as leased work.
- stale `DISPATCHING`: returned to `FAILED` or eligible retry after timeout.
- `DISPATCHED`: terminal.

### Implementation Plan

1. Add or reuse timestamp fields for lease detection.
   - Existing `updatedAt` from `BaseTimeEntity` can be used if reliable.
   - If clearer, add `dispatchingStartedAt`.
2. Add repository method for stale dispatching rows.
   - Example selection:
     - `status = DISPATCHING`
     - `updatedAt <= now - leaseTimeout`
3. Add recovery step before normal dispatch scan.
   - Mark stale `DISPATCHING` as `FAILED`.
   - Set `lastError = "dispatch lease expired"`.
   - Set `nextAttemptAt = now`.
4. Add max attempts and dead-letter policy.
   - Current retry can continue forever.
   - Add `DEAD_LETTERED` status or stop retrying after configured max attempts.
   - If not adding a new status now, at least cap attempts and keep rows visible.
5. Make scheduler batch behavior explicit.
   - Configurable batch size.
   - Configurable dispatch interval.
   - Configurable lease timeout.
6. Add tests.
   - stale `DISPATCHING` becomes retryable,
   - fresh `DISPATCHING` is not stolen,
   - failed dispatch increments attempt and schedules backoff,
   - already dispatched row is ignored.

### Files

- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/entity/ProjectWorkflowOutbox.java`
- `api-server/src/main/java/com/java/bukae/project/entity/ProjectWorkflowOutboxStatus.java`
- `api-server/src/main/java/com/java/bukae/project/repository/ProjectWorkflowOutboxRepository.java`
- `api-server/src/test/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxServiceTest.java`
- `api-server/src/test/java/com/java/bukae/project/persistence/PostgresPersistenceSmokeTest.java`

### Acceptance Criteria

- No outbox row can remain permanently stuck in `DISPATCHING`.
- Tests prove retry behavior without sleeping.
- Logs include outbox id, project id, signal type, attempt count, and next attempt time.

## Phase 3 - Project Workflow Start Consistency

### Goal

Close the last DB/Temporal split-brain path in `ProjectService.createProject()`.

### Current Problem

Project creation persists `Project` and `ProjectView`, then calls `TemporalWorkflowGateway.startProjectWorkflow()` inside the same transaction. If Temporal starts but the DB transaction later fails, the system can create an orphan workflow. If Temporal is temporarily unavailable, project creation fails even though local state could be durable.

### Target Options

Option A: after-commit start.

- Register a transaction synchronization.
- Start workflow only after DB commit.
- Simpler than outbox but no durable retry if dispatch fails.

Option B: outbox-backed start.

- Add `START_PROJECT` outbox signal type.
- Persist start command in the same DB transaction.
- Scheduled dispatcher starts workflow.
- More consistent with other workflow commands.

Preferred: Option B if implementation cost is acceptable. Option A is acceptable only as a short transition if combined with clear operational alerting.

### Implementation Plan

1. Add `START_PROJECT` to outbox signal type.
2. Add start request payload support.
3. Add dispatch branch that calls `startProjectWorkflow`.
4. Update `ProjectService.createProject()`:
   - save project,
   - save projection,
   - save event,
   - enqueue workflow start.
5. Decide how to fill workflow binding:
   - If dispatch result returns workflow id/run id, update project from dispatcher.
   - Or use deterministic workflow id from `projectId` and write it before dispatch.
6. Add tests:
   - project creation saves outbox row,
   - transaction rollback does not create outbox row,
   - duplicate create/start dedupe is stable,
   - Temporal disabled path returns clear error or leaves pending outbox depending on chosen behavior.

### Files

- `api-server/src/main/java/com/java/bukae/project/service/ProjectService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/ProjectWorkflowOutboxService.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/TemporalWorkflowGatewayImpl.java`
- `api-server/src/main/java/com/java/bukae/project/workflow/dto/ProjectWorkflowStartRequest.java`
- outbox entity/repository/test files.

### Acceptance Criteria

- No Temporal workflow starts before project transaction is durable.
- Project creation remains user-facing fast.
- Failed Temporal start is retryable or visible.

## Phase 4 - Auth Failure Surface Hardening

### Goal

Malformed or hostile auth input should produce controlled 401/OAuth failure responses, not unhandled 500s.

### Current Problems

1. `OAuth2AuthorizationRequestCookieCodec.decode()` throws unchecked exceptions for tampered cookies.
2. `HttpCookieOAuth2AuthorizationRequestRepository.loadAuthorizationRequest()` passes decode errors through.
3. `JwtPrincipalAuthenticationConverter` uses `UUID.fromString(jwt.getSubject())`; invalid subject can throw unchecked.
4. `JwtAuthenticationEntryPoint` has expired-token logic based on a request attribute that is not currently set by the Resource Server path.

### Implementation Plan

1. OAuth2 authorization request cookie.
   - Catch decode failures in repository.
   - Delete invalid auth request cookies.
   - Return `null` so OAuth2 failure handler handles the flow.
   - Log at debug or warn without dumping cookie values.
2. JWT principal conversion.
   - Validate subject UUID.
   - Validate required email claim if controllers depend on it.
   - On invalid claim, throw `JwtException` or `OAuth2AuthenticationException` compatible with Resource Server failure handling.
3. Entry point cleanup.
   - Remove unreachable `ExpiredJwtException` branch if Spring Resource Server does not set it.
   - Or map `OAuth2AuthenticationException` error codes into stable error messages.
4. Tests.
   - Tampered OAuth2 auth cookie does not 500.
   - Invalid JWT subject returns 401.
   - Expired JWT returns stable auth error.
   - Missing roles claim behavior is explicit.

### Files

- `api-server/src/main/java/com/java/bukae/security/repository/OAuth2AuthorizationRequestCookieCodec.java`
- `api-server/src/main/java/com/java/bukae/security/repository/HttpCookieOAuth2AuthorizationRequestRepository.java`
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtPrincipalAuthenticationConverter.java`
- `api-server/src/main/java/com/java/bukae/security/jwt/JwtAuthenticationEntryPoint.java`
- related tests under `api-server/src/test/java/com/java/bukae/security/**`

### Acceptance Criteria

- Bad auth input never escapes as generic 500.
- Auth failure logs are useful but do not expose tokens/cookie values.
- Tests cover malformed cookie and malformed JWT claims.

## Phase 5 - Observability Correctness

### Goal

Make logs and alerts match the intended operational story.

### Current Problems

- `RequestMdcFilter` adds `userEmail` after request processing, so controller/service logs still show `ANONYMOUS`.
- `GlobalExceptionHandler` expects `ContentCachingRequestWrapper`, but no filter wraps requests.
- `SlackWebhookService.buildPayload()` can fail if `text` or field values are null because `Map.of` rejects null.
- File logs are written inside the container without a mounted volume or log shipping, so they disappear on redeploy.

### Implementation Plan

1. MDC user context.
   - Split trace-id setup and authenticated user enrichment.
   - After SecurityContext is populated, set `userEmail` before controller execution.
   - Consider placing the user-enrichment filter after Resource Server authentication.
2. Request body caching.
   - Add a bounded `ContentCachingRequestWrapper` filter.
   - Limit body size used for alert snippets.
   - Skip multipart and large binary bodies.
3. Slack payload hardening.
   - Convert null title/message/context values to safe strings.
   - Keep Slack fail-open.
4. Container log policy.
   - Decide whether file appenders are needed.
   - If only Docker logs are used, simplify prod logback to console.
   - If file logs are needed, mount volume or add log shipping.
5. Alert noise policy.
   - Keep expected 4xx suppression.
   - Add future alert aggregation only when volume justifies it.

### Files

- `api-server/src/main/java/com/java/bukae/security/filter/RequestMdcFilter.java`
- new request caching filter if needed
- `api-server/src/main/java/com/java/bukae/exception/GlobalExceptionHandler.java`
- `api-server/src/main/java/com/java/bukae/common/notification/SlackWebhookService.java`
- `api-server/src/main/resources/logback-spring.xml`
- `api-server/Dockerfile`
- `.github/workflows/deploy-api.yml`

### Acceptance Criteria

- Authenticated request logs show `userEmail` during controller/service logs.
- Slack 500 alert cannot fail because the original exception message is null.
- Request payload snippets are available for JSON requests and masked.
- Log storage policy is explicit.

## Phase 6 - Schema Strategy and Postgres CI

### Goal

Keep current disposable DB convenience while making the future production path explicit and testable.

### Current State

- Flyway migration files were removed.
- `spring.jpa.hibernate.ddl-auto` defaults to `update`.
- This is acceptable while the DB can be recreated.
- It is not a long-term production schema governance strategy.

### Implementation Plan

1. Documentation.
   - Add a clear schema lifecycle note:
     - current: disposable Supabase DB, Hibernate `update`,
     - production transition: `validate` + migration tool.
2. Config guard.
   - Keep `SPRING_JPA_HIBERNATE_DDL_AUTO` explicit in deploy.
   - Consider prod warning if value is `update`.
   - Later, fail prod boot unless value is `validate` once data becomes non-disposable.
3. CI.
   - Add `postgresTest` to `ci-api.yml`.
   - Decide whether deploy workflow should also run it or rely on CI branch protection.
4. Test cleanup.
   - Reduce noisy Hibernate drop errors during `postgresTest` shutdown.
   - Consider `create` instead of `create-drop` for Testcontainers if lifecycle noise persists.

### Files

- `api-server/src/main/resources/application.properties`
- `api-server/src/main/resources/application-prod.properties`
- `.github/workflows/ci-api.yml`
- `.github/workflows/deploy-api.yml`
- `README.md`
- docs under `docs/plans` or `docs/architecture`
- `api-server/src/test/java/com/java/bukae/project/persistence/PostgresPersistenceSmokeTest.java`

### Acceptance Criteria

- `postgresTest` runs in at least one CI lane.
- Schema strategy is explicit enough to explain in an interview.
- Shutdown noise from `postgresTest` is reduced or documented as harmless.

## Phase 7 - Test Coverage and Naming Cleanup

### Goal

Make tests communicate actual behavior and catch important negative paths.

### Current Gaps

- Web slice tests are broad but shallow.
- Some test class names do not match tested controller names.
- `ProjectJourneyControllerTest` is under `integration` but uses `@WebMvcTest`.
- `RateLimitFilter` has no dedicated 429 branch test.
- `TemporalWorkerStartupTest` uses timeout-based verification and can be flaky on slow machines.
- `application-test.properties` appears unused unless a test activates the `test` profile.

### Implementation Plan

1. Add focused negative web tests.
   - invalid request body,
   - unauthenticated request,
   - unauthorized project ownership,
   - missing internal token,
   - disallowed refresh origin.
2. Add `RateLimitFilter` unit or slice test.
   - allowed request passes,
   - exhausted bucket returns 429 with standard error body.
3. Rename misleading tests.
   - `ProjectWorkflowControllerTest` should match benchmark controller if that is what it tests.
   - `ProjectIntakeWorkflowControllerTest` should match intake controller.
   - `ProjectPlanningWorkflowControllerTest` should match planning controller.
   - Move `ProjectJourneyControllerTest` out of `integration` or convert it to a true integration test.
4. Stabilize async startup tests.
   - Replace `timeout(2000)` with deterministic executor/hook if feasible.
5. Decide on test profile strategy.
   - Either activate `application-test.properties` consistently,
   - or remove/replace it to avoid false confidence.

### Acceptance Criteria

- Test names match the production class or flow being tested.
- At least one negative path exists for each major controller group.
- Rate-limit branch is covered.
- No flaky timeout-based test remains unless justified.

## Phase 8 - Comment and Documentation Hygiene

### Goal

Bring comments to a professional production style: short, accurate, and invariant-focused.

### Current Comment Issues

- Some comments restate obvious code.
- Some comments describe old behavior.
- Some comments use tutorial tone or decorative markers.
- Some comments are technically inaccurate:
  - OAuth auth request cookie is signed JSON, not encrypted.
  - malicious pattern filter says 400 or 404 but always returns 400.
  - some tests call `@WebMvcTest` slices integration tests.
  - old commerce/shopping wording remains in some user/controller tests.

### Comment Rules

Keep comments when they explain:

- transaction ordering,
- security invariant,
- compatibility reason,
- failure recovery behavior,
- non-obvious framework interaction,
- temporary migration boundary with removal condition.

Remove or rewrite comments that:

- repeat method names or simple code,
- contain emoji/decorative labels in code comments,
- claim implementation details that are no longer true,
- read like a tutorial instead of an operational note,
- mention retired legacy domains.

### Implementation Plan

1. Run comment scan.
   - Search `TODO`, `FIXME`, `legacy`, `임시`, `쇼핑몰`, emoji markers, stale migration words.
2. Fix inaccurate comments first.
3. Trim verbose comments in:
   - `SecurityConfig`
   - `AsyncConfig`
   - `AppConfig`
   - `SlackWebhookService`
   - controller tests
4. Preserve comments around:
   - Resource Server migration compatibility,
   - refresh-token reuse detection,
   - outbox dispatch ordering,
   - schema lifecycle policy.

### Acceptance Criteria

- Comments match runtime behavior.
- No retired commerce/shopping wording remains in active Spring API tests/docs unless referring to historical removal.
- Security and workflow comments explain invariants rather than line-by-line behavior.

## Implementation Order

Recommended sequence:

1. Phase 4 auth failure surface.
2. Phase 5 observability correctness.
3. Phase 2 outbox recovery.
4. Phase 3 project workflow start consistency.
5. Phase 1 deploy health gate and rollback.
6. Phase 6 Postgres CI and schema-policy docs.
7. Phase 7 test naming/coverage cleanup.
8. Phase 8 comment cleanup.

Reasoning:

- Auth and observability fixes are smaller and reduce noisy/unsafe failure surfaces quickly.
- Outbox/start consistency changes affect project lifecycle and should be done before deploy hardening is considered complete.
- Deploy rollback is high impact but mostly workflow scripting; do it after runtime health endpoints and logs are trustworthy.
- Test/comment cleanup should follow behavior changes to avoid churn.

## Required Validation Before Closing

Run locally:

```bash
python3 scripts/check_agent_docs.py
python3 scripts/check_project_contracts.py
git diff --check
cd api-server && ./gradlew --no-daemon test
cd api-server && ./gradlew --no-daemon postgresTest
cd api-server && ./gradlew --no-daemon bootJar
docker compose config --quiet
```

If Docker is unavailable:

- `postgresTest` may be skipped only with an explicit note.
- The active plan must not be moved to completed until `postgresTest` has passed in a Docker-capable environment.

## Completion Criteria

- Deploy workflow has health-gated success and failure diagnostics.
- Outbox cannot permanently stall in `DISPATCHING`.
- Project workflow start is transaction-safe.
- Malformed auth cookies/JWT claims return controlled auth failures.
- Request logs contain trace id and authenticated user during request handling.
- Slack alert payload is null-safe and fail-open.
- Postgres smoke tests run in CI or an explicitly documented CI lane.
- Schema policy is documented as pre-prod `update`, future prod `validate + migration`.
- Tests cover key negative paths.
- Comments are accurate and concise.

## Frontend Impact

No frontend code changes are required by this plan.

Potential frontend-visible behavior changes:

- Auth failure responses may become more consistently `401` instead of occasional `500`.
- Deployment failures should reduce user-visible broken deploy windows.
- No DTO field removals or endpoint renames are planned.
