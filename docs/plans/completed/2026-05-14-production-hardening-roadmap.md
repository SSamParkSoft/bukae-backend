# 2026-05-14 Production Hardening Roadmap

## Status

- State: Completed
- Owner: backend
- Scope: Spring API production hardening for security, deployment, workflow consistency, and verification.
- Non-goal: Frontend implementation changes. Frontend-facing changes are documented as contracts only.

## Implementation Progress

- 2026-05-14: Phase 1 release safety implemented with API CI, deploy test gate, explicit `prod` profile, and Docker healthcheck cleanup.
- 2026-05-14: Phase 2 fail-closed security defaults implemented for production secret validation, profile split, proxy header trust, and refresh-cookie response shape.
- 2026-05-14: Phase 3 implemented for current Bukae AI callbacks with durable project workflow outbox, after-commit dispatch, scheduled retry, canonical payload dedupe, project-scoped planning session lookup, duplicate planning-result/failure no-op guards, and duplicate benchmark/generation completion/failure no-op guards.
- 2026-05-14: Phase 4 implemented with isolated `postgresTest` Testcontainers task covering refresh-token pessimistic lookup and workflow-outbox JSONB/dedupe persistence without slowing the default `test` task. Local Docker-backed execution passed against `postgres:17-alpine`.
- 2026-05-14: Phase 5 partially implemented with expected 4xx Slack suppression by default, 5xx business exception critical routing, async fail-open Slack delivery, Slack-specific short timeout, and documented alert policy.
- Follow-ups: add database uniqueness backstops for natural callback keys if concurrent duplicate callbacks become realistic, and add Slack alert rate-limit aggregation if alert volume grows.

## Background

The API server now follows the target Bukae AI project flow and has a solid baseline:

- Spring Boot 3.5.x and Java 21.
- Spring Security Resource Server JWT validation.
- HttpOnly refresh cookie with opaque refresh token rotation.
- Temporal-backed project workflow orchestration.
- Supabase PostgreSQL and private storage with signed artifact URLs.
- Docker runtime with a non-root user.

The remaining production gaps are not about feature completeness. They are mostly about fail-closed behavior, release gates, workflow dispatch consistency, and real production-path tests.

## Principles

1. Keep user-facing API contracts stable unless a change is explicitly documented.
2. Prefer fail-closed production configuration over permissive fallback defaults.
3. Do not trust client-provided forwarding headers inside application code.
4. Do not send external workflow signals before the owning DB transaction is durable.
5. Make Temporal persistence callbacks idempotent because activities can be retried.
6. Keep local developer convenience in `local` or `test` profiles, never in production defaults.
7. Keep production logs machine-readable and avoid blocking user responses on alert delivery.

## Phase 1 - Immediate Release Safety

### Goals

- Prevent untested code from being deployed.
- Make runtime profile explicit.
- Fix broken healthcheck behavior.
- Disable URL-token fallback by default in deployment.

### Implementation

- Add `.github/workflows/ci-api.yml`.
  - Run on PRs and pushes that touch API server or workflow files.
  - Execute `./gradlew test`.
  - Execute `./gradlew bootJar`.
- Tighten `.github/workflows/deploy-api.yml`.
  - Run test/build before Docker build and push.
  - Set `SPRING_PROFILES_ACTIVE=prod`.
  - Set `APP_OAUTH_ACCESS_TOKEN_QUERY_ENABLED=false` by default.
  - Keep `SPRING_JPA_HIBERNATE_DDL_AUTO=update` only while the DB is disposable.
- Fix `api-server/Dockerfile`.
  - Healthcheck should use a tool installed in the runtime image.
  - Probe `/actuator/health/readiness` once readiness groups are enabled.
- Fix `docker-compose.yml`.
  - Set `SPRING_PROFILES_ACTIVE=local`.
  - Use `CMD-SHELL` healthcheck syntax.
  - Do not use `curl` unless the image installs it.

### Verification

```bash
python3 scripts/check_agent_docs.py
cd api-server && ./gradlew test
cd api-server && ./gradlew bootJar
docker compose config --quiet
```

## Phase 2 - Security Fail-Closed

### Goals

- Remove production boot paths that silently use unsafe defaults.
- Restrict proxy trust.
- Keep refresh-token CSRF defense explicit.
- Hide public metadata in production.

### Implementation

- Split properties by profile.
  - `application.properties`: safe shared defaults.
  - `application-local.properties`: local convenience defaults.
  - `application-prod.properties`: fail-closed production settings.
- Forwarded header handling.
  - Replace wildcard trusted proxy defaults with an explicit property.
  - Stop reading `X-Forwarded-For` directly in `RateLimitFilter`.
  - Stop using `X-Forwarded-Proto` directly in `CookieUtils`.
- Secrets.
  - Production must not boot if these are blank, placeholder, or too short:
    - `APP_JWT_SECRET`
    - `APP_REFRESH_TOKEN_PEPPER`
    - `APP_COOKIE_SIGNING_SECRET`
  - Avoid fallback chains where pepper or cookie signing secret silently reuse the JWT secret in production.
- Actuator and Swagger.
  - Expose only health endpoints publicly.
  - Use minimal health detail in production.
  - Disable or secure Swagger/OpenAPI in production.
- Refresh endpoint.
  - Keep `Origin` or `Referer` validation before refresh rotation.
  - Keep `allow-missing=false` in production.

### Frontend Impact

- No change for the intended cookie-based OAuth/refresh flow.
- If the frontend still reads `accessToken` from OAuth redirect query parameters, that path must be removed before URL-token fallback is deleted entirely.

### Verification

- Spoofed `X-Forwarded-For` must not change rate-limit identity.
- Secure cookie behavior must still work with explicit HTTPS configuration.
- Production profile should deny Swagger docs and return minimal health data.
- Refresh succeeds with allowed origins and fails with disallowed or missing origins in production.

## Phase 3 - Temporal Dispatch Consistency

### Goals

- Prevent DB/Temporal split-brain.
- Make dispatch retryable.
- Make persistence callbacks idempotent.

### Current Risks

- Some services still call Temporal inside a DB transaction.
- Some services use after-commit dispatch but have no durable retry if the dispatch fails.
- Runtime persistence callbacks can be retried by Temporal and must tolerate duplicate delivery.

### Target Design

Add a project workflow outbox:

- Entity: `ProjectWorkflowOutbox`
- Repository: `ProjectWorkflowOutboxRepository`
- Dispatcher: `ProjectWorkflowOutboxDispatcher`
- Fields:
  - `outboxId`
  - `projectId`
  - `workflowId`
  - `signalName`
  - `payload`
  - `dedupeKey`
  - `status`: `PENDING`, `DISPATCHING`, `DISPATCHED`, `FAILED`
  - `attemptCount`
  - `nextAttemptAt`
  - `lastError`
  - `createdAt`
  - `updatedAt`

### Implementation Sequence

1. Add outbox table/entity/repository.
2. Add outbox writer service.
3. Convert direct Temporal signal calls to outbox writes:
   - `ProjectBenchmarkService`
   - `ProjectIntakeService`
   - `ProjectPlanningService`
   - `ProjectBriefService`
   - `ProjectGenerationService`
4. Keep an after-commit immediate dispatch attempt for low latency.
5. Add scheduled retry dispatch for failed or pending rows.
6. Make runtime callbacks idempotent:
   - `completeBenchmarkAnalysis`
   - `completePlanning`
   - `completeGeneration`
   - `recordProjectFailure`
7. Make planning session lookup project-scoped.

### Verification

- Transaction rollback must not dispatch a Temporal signal.
- Dispatch failure after commit must leave a retryable outbox row.
- Duplicate Temporal callback delivery must be no-op or idempotent update.
- A planning session ID from another project must be rejected.

## Phase 4 - PostgreSQL Production-Path Tests

### Goals

- Keep fast H2 tests for unit/slice speed.
- Add PostgreSQL coverage for behavior H2 cannot model reliably.

### Implementation

- Add Testcontainers PostgreSQL test dependency.
- Add focused smoke tests:
  - JSONB persistence.
  - UUID mapping.
  - refresh token locking and rotation.
  - workflow outbox dedupe.
  - project projection update.
- Keep `application-test.properties` for fast tests.
- Add a separate integration test profile only where needed.

### Verification

```bash
cd api-server && ./gradlew test
cd api-server && ./gradlew test --tests '*Postgres*'
cd api-server && ./gradlew postgresTest
```

## Phase 5 - Alerting and Operations

### Goals

- Alerts should be useful and non-blocking.
- Expected 4xx errors should not generate noisy Slack alerts.

### Implementation

- `SlackWebhookService`
  - Use short timeout.
  - Fail open.
  - Prefer async delivery.
  - Add rate limiting or severity routing.
- `GlobalExceptionHandler`
  - Do not alert on expected refresh expiration or validation failures.
  - Alert on unexpected 5xx, Temporal dispatch failures, storage failures, and persistence failures.
- Logging
  - Ensure prod profile is active in deployment.
  - Prefer stdout for container logs.
  - Keep file appenders only if the image creates and owns the log directory.

## Rollout Order

1. Phase 1: release safety and healthchecks.
2. Phase 2: security fail-closed configuration.
3. Phase 5 lightweight alerting fixes.
4. Phase 3 Temporal outbox and idempotency.
5. Phase 4 PostgreSQL integration tests.
6. Switch from `ddl-auto=update` to `ddl-auto=validate` once the schema is intentionally managed.

## Completion Criteria

- CI blocks failed tests before Docker image push.
- Production profile is explicit in deployment.
- Production no longer exposes Swagger or detailed health output.
- URL access-token fallback is disabled by default.
- Forwarded headers are trusted only from known proxy boundaries.
- Temporal signals are either outbox-backed or demonstrably after-commit and retryable.
- Runtime persistence callbacks are idempotent.
- PostgreSQL-specific persistence behavior has automated coverage.
