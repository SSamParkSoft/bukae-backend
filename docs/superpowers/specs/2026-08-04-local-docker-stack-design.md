# Local Docker Stack Design: `bukae-local`

**Date:** 2026-08-04
**Status:** Approved design; documentation-only decision record
**Owner:** Backend Lead
**Scope:** Docker Desktop local verification of Backend and AI together

This document fixes the local integration boundary. It is not an implementation plan and does not authorize product, Docker, database, image, or external-state changes.

## 1. Decision summary

The Backend repository owns one new local Compose project named `bukae-local`. The existing backend-only `docker-compose.yml` remains unchanged until the new stack passes acceptance.

The designed services are:

```text
backend ───────────────┐
                       ├── bukae-local_default ── temporal:7233
ai-worker ─────────────┘
```

- `temporal`: fresh disposable local Temporal development state.
- `backend`: existing Spring API plus its Temporal client/gateway and persistence workers.
- `ai-worker`: existing AI Temporal poller image, forced to `linux/amd64` on arm64 Docker Desktop unless a verified native image is available.
- Supabase PostgreSQL, Supabase Storage, and Gemini remain external.

The new stack uses service names `temporal`, `backend`, and `ai-worker` as the only internal DNS contract. It does not reuse the existing `api-server` service name or stopped container identity.

## 2. Ownership and repository boundary

- The Compose entry point is owned by `/Users/phw/bukae-backend`; the exact new file should be separate from the existing `docker-compose.yml`.
- Backend owns the `backend` service, local project name, network, Temporal service wiring, host ports, and external DB/Storage environment references.
- AI owns its image, AI-owned provider environment names, worker command, cookie-file semantics, temporary work directory, and metrics settings.
- No AI source, Dockerfile, image, or environment secret is copied into the Backend repository.
- No production EC2, AWS, Supabase production data, GPU host, or deployment workflow is part of this design.

## 3. Service contracts

### 3.1 `temporal`

- Runs a pinned, disposable local Temporal development server image; a floating `latest` tag is not acceptable.
- Internal frontend endpoint: `temporal:7233`.
- Namespace: `default`.
- Temporal UI host port: `8233:8233`.
- Frontend port `7233` is internal by default and may be published only for explicit operator inspection.
- State is stored in a named local volume dedicated to `bukae-local`; it must not reuse a production or host Temporal database.
- The service has an image-supported Temporal frontend health check on port 7233. Health must fail when the Temporal frontend cannot answer; UI reachability on port 8233 is a separate diagnostic signal.

### 3.2 `backend`

- Builds from the existing `api-server/Dockerfile` or an equivalent implementation that preserves its Java 21, non-root, `dumb-init`, and port 8080 runtime contract.
- Host port: `8080:8080`.
- Internal service name: `backend`; AI may use `http://backend:8080` only for the optional internal progress sink.
- Required local Temporal values:
  - `APP_TEMPORAL_ENABLED=true`
  - `APP_TEMPORAL_TARGET=temporal:7233`
  - `APP_TEMPORAL_NAMESPACE=default`
  - project lifecycle queue `project-lifecycle`
  - project persistence queue `project-persistence`
  - reference lifecycle queue `reference-intelligence-lifecycle`
  - reference persistence queue `reference-intelligence-persistence`
- Backend registers the project lifecycle, reference lifecycle, project persistence, and reference persistence workers. It does not run the AI analysis worker.
- Existing health contract: `GET /actuator/health`, requiring `status=UP`. This includes the configured database health check but is not by itself proof that the asynchronous Temporal worker startup loop has registered successfully.
- The local stack must set `SPRING_JPA_HIBERNATE_DDL_AUTO=validate`.
- The startup schema compatibility runner must be explicitly disabled with `APP_SCHEMA_REFERENCE_TEMPLATE_COMPATIBILITY_ENABLED=false`. This prevents startup DDL/constraint changes against the external Supabase database.

### 3.3 `ai-worker`

- Uses the verified Python 3.11 slim, non-root AI worker image and existing command `python -m src.platform.temporal_worker` with ffmpeg/ffprobe.
- Image platform on arm64 Docker Desktop: `linux/amd64` emulation is the approved default unless a native image is independently verified.
- Required local Temporal values:
  - `TEMPORAL_TARGET_HOST=temporal:7233`
  - namespace `default`
  - project queue `project-lifecycle`
  - reference analysis queue `reference-intelligence-analysis`
- AI does not poll Backend persistence queues.
- Optional Backend sink: `BUKAE_API_INTERNAL_BASE_URL=http://backend:8080`. It is not required for Temporal worker registration.
- `TEMP_DIR=/tmp/bukae-ai` is backed by a named writable local volume, not tmpfs.
- Runtime-only provider secrets and optional read-only cookie mounts remain AI-repository/operator-owned. They are never copied into the image or committed.
- AI adds no HTTP endpoint. Existing logs must show Temporal connection and worker/poller registration. Existing metrics may be enabled with `METRICS_HOST=0.0.0.0`; optional host port is `9808:9808`.

## 4. External data, secrets, and volumes

### External dependencies

- PostgreSQL/Supabase DB is supplied through the Backend local environment: `POSTGRES_HOST`, `POSTGRES_PORT`, `POSTGRES_DB`, `POSTGRES_USER`, and `POSTGRES_PASSWORD`.
- The Backend JDBC contract remains `sslmode=require` with `prepareThreshold=0`.
- Supabase Storage is supplied through `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`, `SUPABASE_BUCKET_NAME` (default `bukae-project-artifacts`), and signed URL TTL (default 900 seconds).
- Gemini credentials and provider settings remain AI-owned runtime environment values.
- Local verification must use a dedicated non-production Supabase project/schema or an explicitly approved isolated dataset. The stack must not point smoke tests at production data.

### Secret handling

- Each repository supplies its own ignored local environment file; values are injected at container runtime.
- No `.env` contents, provider key, JWT secret, database password, cookie, or service-role key is copied into a Dockerfile, build context, image layer, committed file, or diagnostic log.
- Cookie files, if required by AI source materialization, are mounted read-only and only at the exact file paths required by the existing worker.
- Health and verification output must redact environment values and URLs containing credentials.

### Local volumes

- `bukae-local` Temporal state: disposable named volume, fresh for this stack.
- `bukae-local` AI temporary work: named writable volume mounted at `/tmp/bukae-ai`; cleanup is bounded by the existing AI reaper behavior and explicit volume cleanup.
- No local PostgreSQL, Supabase Storage, or production Temporal volume is introduced.
- No API data volume is required for this verification boundary. API logs remain Docker-managed and bounded by the existing `json-file` policy.

## 5. Startup, health, and error handling

Startup order is a readiness dependency, not merely container creation order:

1. `temporal` starts and passes its frontend health check.
2. `backend` starts with `temporal:7233`, external Supabase values, `ddl-auto=validate`, and compatibility startup DDL disabled.
3. `backend` passes `/actuator/health`.
4. `ai-worker` starts, connects to `temporal:7233`, and registers its project/reference pollers.
5. Verification confirms Backend Temporal worker startup and AI registration logs/metrics before any smoke request is considered valid.

- Temporal unavailable before Backend startup: Backend must remain unhealthy or retry its existing worker startup path; AI must not be treated as ready.
- Supabase DB unavailable: Backend health must fail; no AI worker should be accepted as an integrated-stack success.
- AI Temporal connection failure: the existing worker process may exit/retry according to its current command/runtime behavior; Compose restart policy may retry the process, but no synthetic HTTP health endpoint or product fallback is added.
- Temporal restart: the local stack may restart services, but no workflow is submitted during smoke and no automatic volume reset is allowed.
- API health `UP` without a Temporal registration log is an incomplete startup, not a pass.
- No local smoke step may call a mutating project, analysis, generation, upload, deletion, or billing endpoint.
- Any OOMKilled event, unexpected restart, non-zero exit, or failure to recover after a single-job rehearsal stops capacity testing; the two-concurrent scenario is not attempted.
- If the smallest safe non-production fixture cannot exercise the ffmpeg/Gemini path without real user data or external record mutation, the relevant scenario is `BLOCKED` and requires explicit user action before execution.

## 6. Platform, ports, and Docker Desktop behavior

| Service | Internal contract | Host exposure | Platform |
|---|---|---|---|
| `temporal` | gRPC frontend `7233`, UI `8233` | UI `8233`; frontend optional | host-native Temporal image |
| `backend` | HTTP `8080` | `8080` | native host build allowed |
| `ai-worker` | Temporal poller; optional metrics `9808` | optional `9808` | `linux/amd64` emulation on arm64 |

The Compose project name is always `bukae-local`. The new project must not stop, remove, or rename the existing stopped `bukae-backend` group. Its cleanup is a separate explicit action after successful verification.

## 7. Capacity verification

Capacity verification is a later local measurement gate, not an instruction to run Docker during this documentation task. It must use the implemented `bukae-local` stack and preserve the no-mutation boundary.

### Fixture gate

- Before any job scenario, identify the smallest representative non-production fixture that exercises the relevant ffmpeg capture/materialization and Gemini call path.
- The fixture must be synthetic or explicitly operator-supplied non-production media, contain no real user data, use dedicated non-production credentials/quota, and have a documented cleanup path for local files, AI temporary volume contents, and disposable Temporal state.
- The fixture must not create or mutate production or external DB/Storage records. If the current path necessarily persists external records or no safe fixture exists, mark the scenario `BLOCKED` and request explicit user action; do not substitute real user data.

### Scenarios and sampling

Run these scenarios in order:

1. **Idle baseline:** after all three services are healthy, wait 10 minutes and capture stable idle memory.
2. **One analysis:** run one representative fixture job only after idle is stable; capture the full job, terminal state, and post-job recovery.
3. **Two concurrent analyses:** run two concurrent fixture jobs only if the one-job run has no OOM/restart/non-zero exit and returns to a healthy post-job state.

Sample `temporal`, `backend`, and `ai-worker` with a useful fixed cadence of 5 seconds using redacted `docker stats` output. Store raw measurements, derived summaries, restart/OOM/exit inspection, and post-job recovery observations only under:

`/Users/phw/Documents/bukae/.bukae-memory/ram/local-docker-stack-20260804/capacity/`

Each scenario records, at minimum:

- current and peak memory per container;
- aggregate current and peak container memory across all three services;
- container restart count, `OOMKilled`, and exit status;
- job terminal state and service health after completion;
- Docker Desktop host/VM memory context and architecture/emulation mode.

The records must exclude secrets, environment values, cookies, raw video, raw Gemini payloads, and raw user data. Measurements and logs are never committed.

### Estimate and decision rule

Use the measured aggregate container peak, not an average:

```text
estimated required host capacity = (aggregate container peak × 1.30) + 512 MiB host/OS allowance
```

- Treat `t3.small` (2 GiB) as viable only when the estimate fits within 2 GiB, every allowed scenario has no OOM/restart, and post-job recovery is acceptable.
- If the estimate does not fit, or any scenario has unacceptable recovery/OOM/restart behavior, recommend `t3a.medium` with 4 GiB instead.
- This is a Docker Desktop estimate only. Final capacity validation must repeat the same-image measurement on the actual EC2 instance before deployment decisions.
- Do not add hard container memory limits before measurement. If `t3.small` appears viable, a later constrained rehearsal may be proposed as a separate gate; it is not part of this design revision.

## 8. Acceptance and verification

Acceptance is read-only with respect to product data and does not submit production work:

1. Compose config resolves successfully with the operator's local env files, service names, project name, networks, volumes, and health dependencies visible without printing secret values.
2. Backend and AI images build or import successfully; AI architecture is confirmed as `linux/amd64` under Docker Desktop emulation, and Backend uses the selected native/emulated architecture intentionally.
3. Temporal health succeeds, UI `http://127.0.0.1:8233` is reachable, and the disposable Temporal state is isolated from any existing Temporal state.
4. Backend `http://127.0.0.1:8080/actuator/health` returns `status=UP`; logs show Temporal worker startup for the configured lifecycle and persistence workers.
5. AI logs show Temporal client connection and registration/polling for `project-lifecycle` and `reference-intelligence-analysis`. If metrics are enabled, the existing metrics endpoint is reachable on `9808` and reports worker signals.
6. Stop and restart preserve service configuration and local volumes without submitting work. A restart must not require `down -v`.
7. A redacted image/history/log audit finds no secret value, cookie content, service-role key, JWT, database password, or Gemini key.
8. Capacity verification has an approved safe fixture, or the affected job scenario is explicitly recorded as blocked for user action; no real user data or external record is used.
9. Idle, one-job, and conditionally two-job measurements record per-container/aggregate peak memory, restart count, `OOMKilled`, exit status, and post-job recovery in task RAM.
10. The capacity estimate applies the `peak × 1.30 + 512 MiB` formula and records the `t3.small` versus 4 GiB `t3a.medium` recommendation, with final EC2 measurement still required.
11. No SQL, Supabase Storage mutation, project API mutation, Temporal workflow submission, push, deployment, or production state change occurs during acceptance.

## 9. Cleanup and rollback

- Normal stop preserves the new stack's local volumes and the existing stopped Backend group.
- `docker compose -p bukae-local down -v` is the destructive local reset and requires explicit user confirmation immediately before execution. It discards only the disposable local Temporal and AI temporary volumes.
- If the new stack fails, stop/remove only the `bukae-local` project and leave the existing backend-only Compose group untouched. No source rollback is implied.
- The safe rollback boundary is the previously existing Backend-only Compose configuration plus its prior external Temporal/Supabase settings. No production rollback, database restore, or AWS operation is part of this design.
- In-flight local Temporal workflows must be absent before a volume reset; otherwise the reset is blocked and requires a separate operator decision.

## 10. Exclusions

- No production EC2 or AI-worker co-location design.
- No AWS, SSM, Docker registry, deployment workflow, or image publication changes.
- No new Backend or AI HTTP endpoint.
- No application-level readiness API, queue semantics, persistence schema, Temporal workflow contract, or AI provider contract changes.
- No local PostgreSQL/Supabase emulator, local Gemini emulator, RabbitMQ/Celery stack, monitoring stack migration, or frontend changes.
- No modification of the existing `docker-compose.yml` until this design is separately implemented and verified.
- No hard Docker memory limit is introduced by this design; constrained rehearsal is a later optional gate.

## 11. Open decisions and fixed assumptions

The following are explicit operator/implementation decisions, not hidden placeholders:

- **Temporal server image tag:** implementation must select and pin a non-floating image compatible with the local dev server and its frontend health probe. No image tag exists in the current Backend Compose contract.
- **Temporal frontend host port:** keep 7233 internal by default; publish it only when operator inspection requires it.
- **AI metrics exposure:** use existing AI metrics/log signals for diagnostics; publish host port 9808 only when metrics are enabled. No AI code change is authorized to create a health endpoint.
- **External Supabase target:** a dedicated non-production/isolated target is mandatory for local verification; credentials and exact target are supplied by the operator outside this document.
- **Representative fixture:** the implementation owner must identify the smallest safe non-production fixture before job scenarios; absence of a safe fixture is an explicit user-action blocker, not permission to use real data.

All service names, internal DNS names, queue names, namespace, host ports, volume isolation, secret boundary, startup order, no-mutation rule, and existing-backend-group preservation are fixed by this design.

## 12. Self-review

- Existing Backend-only Compose is explicitly preserved.
- The loopback Temporal default is replaced in the new design with `temporal:7233`.
- External Supabase remains external, while `ddl-auto=validate` and compatibility-runner disablement prevent startup schema mutation.
- AI is treated as a non-HTTP Temporal poller; no invented readiness endpoint is required.
- AI amd64 emulation is local-only and does not imply EC2 production support.
- Volumes are disposable but not tmpfs; destructive reset requires confirmation.
- Capacity testing measures first, adds no premature hard memory cap, and separates Docker Desktop estimates from final EC2 validation.
- The two-concurrent scenario is gated on a healthy single-job run and safe fixture; failure stops escalation rather than weakening the safety boundary.
- Measurement artifacts remain task-local and exclude secrets/raw user data.
- No secret, product data, production work, Docker state, or external system is changed by this design document.
