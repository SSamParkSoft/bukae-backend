# Implementation Plan: Loki readiness diagnostics

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Add bounded, evidence-producing Loki readiness diagnostics and prove
that deployment runs the repository's exact smoke-check artifact.

**Architecture:** A sourceable smoke-check state machine performs bounded local
readiness observation; the existing deployment builder synchronizes its exact
artifact under the existing host lock; static CI checks enforce provenance and
ordering.

**Tech Stack:** Bash, curl, Docker CLI read-only inspection, sha256sum,
base64, jq, GitHub Actions, and AWS SSM's existing RunShellScript path.

## Global Constraints

- Change only the approved five files; do not change API Java, SQL, AI,
  frontend, Loki configuration, Docker Compose, or another repository.
- Keep the current API start/health rollback behavior separate from Loki
  readiness. Loki diagnostics never mutate, restart, replace, or roll back
  bukae-api-server or bukae-loki.
- Do not push, open a PR, deploy, invoke SSM, mutate EC2/Docker, or retry a
  failed deployment automatically.
- A generated SSM command must never print source bytes, raw Loki bodies/logs,
  credentials, query strings, or user identifiers.

## Base, approval, and boundaries

- Base this plan on fresh `origin/main`:
  `11fd2b6ae47642aaa67e64fbbe597a77de3ccb4b`.
- The existing dirty `/Users/phw/bukae-backend` `main` worktree is not a
  source or execution workspace for implementation. It remains untouched.
- Planning worktree:
  `/Users/phw/bukae-backend/.bukae-worktrees/backend-loki-readiness-diagnostics-plan-20260810`.
- Approved design source:
  `/Users/phw/bukae-backend/.bukae-worktrees/backend-loki-diagnostic-design-doc-20260810/docs/superpowers/specs/2026-08-10-loki-readiness-diagnostics-design.md`
  (commit `819605edf523ca7da8396af27e97d3905a5824eb`, SHA-256
  `7d1dce3862d00594671ef9fddc10401ba6de606d91710140ef693f02fde57ac0`).
- This plan changes only the monitoring smoke/deployment support surface. It
  does not change API behavior, Loki configuration, database/SQL, AI, frontend,
  or production state.
- Existing API start/health rollback behavior remains unchanged. A Loki
  readiness failure never invokes API rollback, API restart, or container
  replacement.

## Revision-compliant task contract

The following six reviewer-sized tasks are authoritative. Each task fixes its
exact files and interfaces, starts with checkbox TDD steps, gives a complete
test or implementation snippet, names exact fail/pass commands and expected
output, and ends with its commit command. The approved five-file scope is
unchanged.

### Task 1 — Focused harness first

Files: create scripts/test_loki_readiness.sh only.

Interfaces: source ops/monitoring/smoke-check.sh after its normal-script guard;
call check_loki_readiness with no arguments; print exactly
loki readiness focused tests: PASS on success. Stub curl, docker, sudo, and
sleep as shell functions. No network or production command is allowed.

TDD:

- [ ] Add this complete dependency-free harness skeleton and fill only the
  named status cases; every assertion is executable and must remain fail-closed.

~~~bash
#!/usr/bin/env bash
set -euo pipefail
ROOT_DIR=$(cd "$(dirname "$BASH_SOURCE[0]")/.." && pwd)
SMOKE="$ROOT_DIR/ops/monitoring/smoke-check.sh"
TMP=$(mktemp -d /tmp/bukae-loki-test.XXXXXX)
CURL_ERR_FILE="$TMP/curl.err"
: > "$CURL_ERR_FILE"
trap 'rm -rf "$TMP"' EXIT
die() { printf 'loki readiness focused tests: FAIL: %s\n' "$1" >&2; exit 1; }
has() { grep -Fq "$2" "$1" || die "missing marker"; }
not_has() { ! grep -Fq "$2" "$1" || die "forbidden marker"; }
count_is() { [[ "$(grep -Fc "$2" "$1" || true)" == "$3" ]] || die "wrong count"; }
CURL_STEP=0
CASE_NAME=healthy
curl() {
  local output status body
  output=
  while (( $# )); do
    case "$1" in
      -o) output="$2"; shift 2 ;;
      -w) shift 2 ;;
      --max-time) shift 2 ;;
      *) shift ;;
    esac
  done
  CURL_STEP=$((CURL_STEP + 1))
  status=503
  body=not-ready
  case "$CASE_NAME:$CURL_STEP" in
    healthy:1|recovered:2|transport:2|marker:2) status=200; body=ready ;;
    marker:1) status=200; body=warming ;;
    transport:1) return 1 ;;
    redaction:1) body='token-secret-123456789 password=hunter2 https://example.test/?id=user-id-987654321' ;;
  esac
  printf '%s' "$body" > "$output"
  printf '%s' "$status"
}
sleep() { SLEEP_COUNT=$((SLEEP_COUNT + 1)); }
sudo() { "$@"; }
docker() { printf 'docker %s\n' "$*" >> "$TRACE"; return 1; }
run_case() {
  CASE_NAME="$1"; expected="$2"; CURL_STEP=0; SLEEP_COUNT=0
  TRACE="$TMP/$CASE_NAME.trace"; : > "$TRACE"
  output="$TMP/$CASE_NAME.out"
  if { source "$SMOKE"; failures=0; LOKI_URL=http://127.0.0.1:3100; check_loki_readiness; } > "$output" 2>&1; then result=0; else result=$?; fi
  [[ "$result" == "$expected" ]] || die "$CASE_NAME exit"
  not_has "$output" 'docker stop'; not_has "$output" 'docker rm'
  not_has "$output" 'docker run'; not_has "$output" 'docker restart'
  not_has "$output" rollback
}
run_case healthy 0
count_is "$TMP/healthy.out" 'LOKI_READINESS state=HEALTHY' 1
count_is "$TMP/healthy.out" '[WARN]' 0
run_case recovered 0
count_is "$TMP/recovered.out" 'LOKI_READINESS state=OBSERVING' 1
count_is "$TMP/recovered.out" 'LOKI_READINESS state=RECOVERED' 1
count_is "$TMP/recovered.out" '[WARN]' 1
[[ "$CURL_STEP" == 2 && "$SLEEP_COUNT" == 1 ]] || die recovery-bound
run_case transport 0
run_case marker 0
run_case redaction 1
terminal_output="$TMP/terminal.out"
CASE_NAME=terminal; CURL_STEP=0; SLEEP_COUNT=0
if { source "$SMOKE"; failures=0; check_loki_readiness; } > "$terminal_output" 2>&1; then die terminal-pass; fi
[[ "$CURL_STEP" == 7 && "$SLEEP_COUNT" == 6 ]] || die terminal-bound
has "$terminal_output" 'LOKI_READINESS state=TERMINAL_FAILURE'
not_has "$TMP/redaction.out" hunter2; not_has "$TMP/redaction.out" 'https://example.test'
has "$TMP/redaction.out" 'LOKI_LOG_SUMMARY ring=UNKNOWN'
grep -Eq 'observed_at_utc=[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z' "$TMP/redaction.out" || die utc
grep -Eq 'elapsed_seconds=([0-9]|[12][0-9]|30)' "$TMP/redaction.out" || die elapsed
printf 'loki readiness focused tests: PASS\n'
~~~

- [ ] Run before implementation:

~~~bash
bash scripts/test_loki_readiness.sh
~~~

Expected: nonzero output containing check_loki_readiness: command not found.

- [ ] Run after Task 2. Expected exactly:

~~~text
loki readiness focused tests: PASS
~~~

- [ ] Commit with:

~~~bash
git add scripts/test_loki_readiness.sh
git commit -m "test: add Loki readiness focused harness"
~~~

### Task 2 — Readiness state machine and diagnostics

Files: modify ops/monitoring/smoke-check.sh only.

Interfaces: probe_loki_readiness sets LOKI_HTTP_STATUS, LOKI_RESPONSE_BODY,
LOKI_READY_MARKER_PRESENT; redact_loki_body writes one bounded redacted line;
capture_loki_snapshot(state, status, marker, body, elapsed) writes only the
allowlisted LOKI_* lines; check_loki_readiness returns 0 for HEALTHY/RECOVERED
and 1 for TERMINAL_FAILURE while incrementing failures once; main owns the
existing top-level flow and the standard BASH_SOURCE[0] equals $0 guard.

TDD:

- [ ] Add the following complete control-flow snippet beside http_contains.
  Every named evidence helper must be defined in the same file; failed
  read-only commands return UNKNOWN and never affect readiness state.

~~~bash
CURL_ERR_FILE=
ensure_curl_err_file() {
  [[ -n "$CURL_ERR_FILE" && -f "$CURL_ERR_FILE" ]] && return
  CURL_ERR_FILE=$(mktemp /tmp/bukae-monitoring-smoke-curl.XXXXXX)
}
cleanup_curl_err_file() {
  [[ -n "$CURL_ERR_FILE" ]] && rm -f "$CURL_ERR_FILE"
}
now_utc() { date -u '+%Y-%m-%dT%H:%M:%SZ'; }
redact_loki_body() {
  local value="$1"
  [[ -n "$value" ]] || { printf UNKNOWN; return; }
  value=$(printf '%s' "$value" | tr '\r\n' '  ' | sed -E -e 's#(token|password|secret|authorization)[=:][^ ,;]*#\1=REDACTED#gi' -e 's#https?://[^ ]+#URL_REDACTED#g' -e 's#([?&][A-Za-z0-9_.-]+)=([^& ]*)#\1=REDACTED#g' -e 's#[A-Za-z0-9_-]{20,}#ID_REDACTED#g')
  value=$(printf '%s' "$value" | tr -c '[:alnum:] .,:;_=-' '?' | cut -c1-160)
  [[ -n "$value" ]] && printf '%s' "$value" || printf UNKNOWN
}
probe_loki_readiness() {
  local body_file
  ensure_curl_err_file
  body_file=$(mktemp /tmp/bukae-loki-ready.XXXXXX)
  if LOKI_HTTP_STATUS=$(curl -sS -o "$body_file" -w '%{http_code}' --max-time 5 "$LOKI_URL/ready" 2>"$CURL_ERR_FILE"); then :; else LOKI_HTTP_STATUS=000; fi
  [[ "$LOKI_HTTP_STATUS" =~ ^[0-9]{3}$ ]] || LOKI_HTTP_STATUS=000
  LOKI_RESPONSE_BODY=$(cat "$body_file" 2>/dev/null || true); rm -f "$body_file"
  [[ "$LOKI_RESPONSE_BODY" == *ready* ]] && LOKI_READY_MARKER_PRESENT=true || LOKI_READY_MARKER_PRESENT=false
}
log_category_count() {
  local category="$1" pattern raw
  case "$category" in
    ring) pattern='ring' ;;
    ingester) pattern='ingester' ;;
    compactor) pattern='compactor' ;;
    scheduler) pattern='scheduler' ;;
    storage) pattern='storage' ;;
    permission) pattern='permission|denied' ;;
    timeout) pattern='timeout|timed out' ;;
    failed) pattern='failed|error' ;;
    *) printf UNKNOWN; return ;;
  esac
  if ! command -v sudo >/dev/null 2>&1 || ! command -v docker >/dev/null 2>&1; then
    printf UNKNOWN
    return
  fi
  raw=$(sudo docker logs --since 30s --tail 200 bukae-loki 2>/dev/null || true)
  [[ -n "$raw" ]] && printf '%s' "$raw" | grep -Eic "$pattern" || printf 0
}
capture_loki_snapshot() {
  local state="$1" status="$2" marker="$3" body="$4" elapsed="$5"
  local excerpt service container stats started restart oom health cpu memory percent
  excerpt=$(redact_loki_body "$body")
  printf 'LOKI_READINESS state=%s observed_at_utc=%s readiness_url=%s http_status=%s ready_marker_present=%s elapsed_seconds=%s\n' "$state" "$(now_utc)" "$LOKI_URL/ready" "$status" "$marker" "$elapsed"
  printf 'LOKI_READINESS_BODY ready_marker=%s body_excerpt=%s\n' "$marker" "$excerpt"
  if command -v sudo >/dev/null 2>&1 && command -v docker >/dev/null 2>&1; then
    service=$(sudo docker inspect --format '{{.State.Running}}|{{.State.ExitCode}}' bukae-loki 2>/dev/null || true)
    container=$(sudo docker inspect --format '{{.State.StartedAt}}|{{.RestartCount}}|{{.State.OOMKilled}}|{{if .State.Health}}{{.State.Health.Status}}{{else}}UNKNOWN{{end}}' bukae-loki 2>/dev/null || true)
    stats=$(sudo docker stats --no-stream --format '{{.CPUPerc}}|{{.MemUsage}}|{{.MemPerc}}' bukae-loki 2>/dev/null || true)
  else
    service=; container=; stats=
  fi
  if [[ "$service" == *'|'* ]]; then
    IFS='|' read -r started restart <<< "$service"
    printf 'LOKI_SERVICE name=bukae-loki running=%s exit_code=%s\n' "$started" "$restart"
  else
    printf 'LOKI_SERVICE name=UNKNOWN running=UNKNOWN exit_code=UNKNOWN\n'
  fi
  if [[ "$container" == *'|'* ]]; then
    IFS='|' read -r started restart oom health <<< "$container"
    printf 'LOKI_CONTAINER started_at=%s restart_count=%s oom_killed=%s health=%s\n' "$started" "$restart" "$oom" "$health"
  else
    printf 'LOKI_CONTAINER started_at=UNKNOWN restart_count=UNKNOWN oom_killed=UNKNOWN health=UNKNOWN\n'
  fi
  if [[ "$stats" == *'|'* ]]; then
    IFS='|' read -r cpu memory percent <<< "$stats"
    printf 'LOKI_RESOURCES cpu_percent=%s memory_usage=%s memory_percent=%s\n' "$cpu" "$memory" "$percent"
  else
    printf 'LOKI_RESOURCES cpu_percent=UNKNOWN memory_usage=UNKNOWN memory_percent=UNKNOWN\n'
  fi
  printf 'LOKI_LOG_SUMMARY ring=%s ingester=%s compactor=%s scheduler=%s storage=%s permission=%s timeout=%s failed=%s\n' "$(log_category_count ring)" "$(log_category_count ingester)" "$(log_category_count compactor)" "$(log_category_count scheduler)" "$(log_category_count storage)" "$(log_category_count permission)" "$(log_category_count timeout)" "$(log_category_count failed)"
}
check_loki_readiness() {
  local started now elapsed attempt
  started=$(date +%s); probe_loki_readiness
  if [[ "$LOKI_HTTP_STATUS" == 200 && "$LOKI_READY_MARKER_PRESENT" == true ]]; then
    printf 'LOKI_READINESS state=HEALTHY observed_at_utc=%s readiness_url=%s http_status=200 ready_marker_present=true elapsed_seconds=0\n' "$(now_utc)" "$LOKI_URL/ready"; return 0
  fi
  capture_loki_snapshot OBSERVING "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" 0
  for attempt in 1 2 3 4 5 6; do
    sleep 5; probe_loki_readiness; now=$(date +%s); elapsed=$((now - started)); (( elapsed > 30 )) && elapsed=30
    if [[ "$LOKI_HTTP_STATUS" == 200 && "$LOKI_READY_MARKER_PRESENT" == true ]]; then
      capture_loki_snapshot RECOVERED "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" "$elapsed"; warn 'LOKI readiness recovered'; return 0
    fi
  done
  capture_loki_snapshot TERMINAL_FAILURE "$LOKI_HTTP_STATUS" "$LOKI_READY_MARKER_PRESENT" "$LOKI_RESPONSE_BODY" 30
  fail 'Loki readiness failed after bounded observation'; return 1
}
~~~

  At the first two executable lines of main, add exactly:

~~~bash
ensure_curl_err_file
trap cleanup_curl_err_file EXIT
~~~

  The focused harness initializes CURL_ERR_FILE to its own temporary file
  before sourcing the smoke script, so tests neither leak a file nor contact a
  service.

  The snapshot helper must emit observed_at_utc, fixed local readiness URL,
  status, marker, elapsed, bounded body excerpt, service/container/resource
  fields, and fixed ring/ingester/compactor/scheduler/storage/permission/
  timeout/failed counts. It may use only read-only docker inspect and one
  docker stats --no-stream sample. No raw logs or response bodies.

- [ ] Move existing top-level execution into main, call readiness
  conditionally so queries still run after terminal readiness, and add the
  source guard without changing generic http_contains.
- [ ] Run:

~~~bash
bash -n ops/monitoring/smoke-check.sh
bash scripts/test_loki_readiness.sh
~~~

Expected: syntax exit 0 and loki readiness focused tests: PASS.

- [ ] Commit:

~~~bash
git add ops/monitoring/smoke-check.sh
git commit -m "fix: add bounded Loki readiness diagnostics"
~~~

### Task 3 — Source digest, staging, atomic install, and readback

Files: modify scripts/build_api_ssm_parameters.sh only.

Interfaces: builder computes digest/bytes from the tracked smoke source; remote
commands stay under FD 9; target is
/home/ubuntu/monitoring/smoke-check.sh; success is
SMOKE_CHECK_SOURCE_SYNC=PASS source_sha256=HEX installed_sha256=HEX; failure is
SMOKE_CHECK_SOURCE_SYNC=FAIL reason=PROVENANCE and exits before smoke.

TDD:

- [ ] Add this complete builder-side preflight before commands_template:

~~~bash
ROOT_DIR=$(cd "$(dirname "$BASH_SOURCE[0]")/.." && pwd)
SMOKE_SOURCE="$ROOT_DIR/ops/monitoring/smoke-check.sh"
command -v sha256sum >/dev/null 2>&1 || { echo sha256sum-required >&2; exit 1; }
command -v base64 >/dev/null 2>&1 || { echo base64-required >&2; exit 1; }
[[ -f "$SMOKE_SOURCE" ]] || { echo tracked-smoke-source-missing >&2; exit 1; }
SMOKE_SOURCE_SHA256=$(sha256sum "$SMOKE_SOURCE" | awk '{print $1}')
SMOKE_SOURCE_BASE64=$(base64 < "$SMOKE_SOURCE" | tr -d '\r\n')
[[ "$SMOKE_SOURCE_SHA256" =~ ^[0-9a-f]{64}$ ]] || { echo invalid-smoke-digest >&2; exit 1; }
[[ -n "$SMOKE_SOURCE_BASE64" ]] || { echo empty-smoke-source >&2; exit 1; }
~~~

- [ ] Replace the existing one-line host smoke invocation with this complete
  source-sync-and-invocation command template. The builder
  replaces exactly __SMOKE_SOURCE_SHA256__ and __SMOKE_SOURCE_BASE64__ with
  jq --arg before it emits JSON, and the Task 4 checker rejects either token
  if it survives. The source bytes flow only from printf to base64 to tee with
  tee output redirected; no command prints them.

~~~bash
SMOKE_SOURCE_SHA256='__SMOKE_SOURCE_SHA256__'
SMOKE_SOURCE_BASE64='__SMOKE_SOURCE_BASE64__'
SMOKE_DIR=/home/ubuntu/monitoring
SMOKE_PATH="$SMOKE_DIR/smoke-check.sh"
SMOKE_TMP=
SMOKE_SYNC_PASS='SMOKE_CHECK_SOURCE_SYNC=PASS'
SMOKE_SYNC_FAIL='SMOKE_CHECK_SOURCE_SYNC=FAIL'

fail_smoke_source_sync() {
  printf '%s reason=PROVENANCE\n' "$SMOKE_SYNC_FAIL"
  exit 1
}

cleanup_smoke_source_sync() {
  if [[ -n "$SMOKE_TMP" ]]; then
    sudo rm -f "$SMOKE_TMP" >/dev/null 2>&1 || true
  fi
  flock -u 9 || true
  exec 9>&- || true
}

trap cleanup_smoke_source_sync EXIT

[[ -f "$SMOKE_PATH" ]] || fail_smoke_source_sync
SMOKE_OWNER=$(sudo stat -c '%u' "$SMOKE_PATH" 2>/dev/null) || fail_smoke_source_sync
SMOKE_GROUP=$(sudo stat -c '%g' "$SMOKE_PATH" 2>/dev/null) || fail_smoke_source_sync
case "$SMOKE_OWNER" in ''|*[!0-9]*) fail_smoke_source_sync ;; esac
case "$SMOKE_GROUP" in ''|*[!0-9]*) fail_smoke_source_sync ;; esac

SMOKE_TMP=$(sudo mktemp "$SMOKE_DIR/.smoke-check.sh.XXXXXX" 2>/dev/null) || fail_smoke_source_sync
printf '%s' "$SMOKE_SOURCE_BASE64" | base64 --decode | sudo tee "$SMOKE_TMP" >/dev/null || fail_smoke_source_sync
SMOKE_STAGED_SHA=$(sudo sha256sum "$SMOKE_TMP" 2>/dev/null | awk '{print $1}') || fail_smoke_source_sync
[[ "$SMOKE_STAGED_SHA" == "$SMOKE_SOURCE_SHA256" ]] || fail_smoke_source_sync
sudo chmod 0755 "$SMOKE_TMP" || fail_smoke_source_sync
sudo chown "$SMOKE_OWNER:$SMOKE_GROUP" "$SMOKE_TMP" || fail_smoke_source_sync
sudo mv -f "$SMOKE_TMP" "$SMOKE_PATH" || fail_smoke_source_sync
SMOKE_TMP=
SMOKE_INSTALLED_SHA=$(sudo sha256sum "$SMOKE_PATH" 2>/dev/null | awk '{print $1}') || fail_smoke_source_sync
[[ "$SMOKE_INSTALLED_SHA" == "$SMOKE_SOURCE_SHA256" ]] || fail_smoke_source_sync
printf '%s source_sha256=%s installed_sha256=%s\n' "$SMOKE_SYNC_PASS" "$SMOKE_SOURCE_SHA256" "$SMOKE_INSTALLED_SHA"
if [[ -x "$SMOKE_PATH" ]]; then
  "$SMOKE_PATH"
else
  fail_smoke_source_sync
fi
~~~

- [ ] Keep the existing lock acquisition before this block. The replacement
  EXIT trap releases that same FD 9 lock after removing only the temporary
  same-directory staged file. Missing target, nonnumeric owner/group, decode,
  staged digest, chmod, chown, atomic move, installed readback, or executable
  check failure emits the stable FAIL marker and exits before smoke execution.
- [ ] Run after Task 4:

~~~bash
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
~~~

Expected:

~~~text
deploy workflow contract check: PASS
deployment lock contract: PASS
~~~

- [ ] Commit:

~~~bash
git add scripts/build_api_ssm_parameters.sh
git commit -m "fix: verify smoke-check provenance before deployment"
~~~

### Task 4 — Fail-closed deployment contract

Files: modify scripts/check_deploy_api_workflow.sh only; run
scripts/check_deploy_lock_contract.py unchanged.

Interfaces: checker exits 0 with deploy workflow contract check: PASS; it exits
nonzero for malformed JSON, empty commands, unresolved source markers, missing
path/digest/staging/owner/readback/cleanup markers, or bad order.

TDD:

- [ ] Keep every current quoted-JSON, send-command, empty-command-id, polling,
  lock, required-variable, and no-AWS assertion. Replace only fixed command
  count with this structural jq assertion:

~~~bash
jq -e '.commands as $commands
  | ($commands | length > 0)
  and ([$commands[] | select(type != "string" or length == 0)] | length == 0)
  and ([$commands[] | select(test("__SMOKE_CHECK_|__SMOKE_SOURCE_(SHA256|BASE64)__|BASE64_SOURCE_BYTES|SOURCE_SHA256"))] | length == 0)
  and any($commands[]; contains("/var/lock/bukae-deploy.lock"))
  and any($commands[]; contains("SMOKE_CHECK_SOURCE_SYNC=PASS"))
  and any($commands[]; contains("SMOKE_CHECK_SOURCE_SYNC=FAIL reason=PROVENANCE"))
  and any($commands[]; contains("/home/ubuntu/monitoring/smoke-check.sh"))
  and any($commands[]; contains("stat -c"))
  and any($commands[]; contains("base64 --decode"))
  and any($commands[]; contains("sha256sum"))
  and any($commands[]; contains("chown"))
  and any($commands[]; contains("chmod 0755"))
  and any($commands[]; contains("mv -f"))
  and any($commands[]; contains("docker image prune"))' <<< "$parameters_json" >/dev/null ||
  fail "builder emitted invalid or incomplete source-sync contract"
~~~

- [ ] Add command-index assertions proving lock < API health pass < source
  staged < temporary digest verified < installed readback verified < smoke
  invocation < prune, and assert both source path triggers.
- [ ] Red command before Tasks 3 and 5:

~~~bash
bash scripts/check_deploy_api_workflow.sh
~~~

Expected: nonzero output identifying the missing source-sync contract.
- [ ] Green commands and expected output:

~~~bash
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
~~~

~~~text
deploy workflow contract check: PASS
deployment lock contract: PASS
~~~

- [ ] Commit:

~~~bash
git add scripts/check_deploy_api_workflow.sh
git commit -m "test: enforce smoke source deployment contract"
~~~

### Task 5 — Approved workflow path triggers only

Files: modify .github/workflows/deploy-api.yml only.

Interfaces: the existing main push workflow also triggers for the two tracked
source files; test-api, image identity, SSM send/poll, concurrency, and API
rollback remain unchanged.

TDD:

- [ ] Add exactly:

~~~yaml
      - 'ops/monitoring/smoke-check.sh'
      - 'scripts/build_api_ssm_parameters.sh'
~~~

- [ ] Do not add a new workflow, AWS action, manual SSM route, retry, Loki
  configuration path, or Compose path.
- [ ] Run:

~~~bash
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
python3 scripts/check_agent_docs.py
~~~

Expected output includes deploy workflow contract check: PASS and deployment
lock contract: PASS.
- [ ] Commit:

~~~bash
git add .github/workflows/deploy-api.yml
git commit -m "ci: deploy when monitoring smoke source changes"
~~~

### Task 6 — Final gates and stop review

Files: read-only verification of the five scoped files; no sixth file.

Interfaces: all shell syntax, focused, static, lock, docs, Gradle, and diff
gates exit successfully; git diff --check is silent.

TDD:

- [ ] Run exactly:

~~~bash
bash -n ops/monitoring/smoke-check.sh
bash -n scripts/build_api_ssm_parameters.sh
bash -n scripts/check_deploy_api_workflow.sh
bash scripts/test_loki_readiness.sh
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
python3 scripts/check_agent_docs.py
(cd api-server && ./gradlew --no-daemon test)
(cd api-server && ./gradlew --no-daemon postgresTest)
(cd api-server && ./gradlew --no-daemon bootJar)
git diff --check
git status --short
~~~

Expected markers:

~~~text
loki readiness focused tests: PASS
deploy workflow contract check: PASS
deployment lock contract: PASS
~~~

- [ ] Stop on terminal readiness, provenance failure, digest/owner mismatch,
  unknown installed artifact, raw-output regression, unresolved marker, order
  failure, failed gate, SSM non-success, image publish failure, or API health
  failure. Never retry automatically.
- [ ] Future implementation commit:

~~~bash
git add ops/monitoring/smoke-check.sh scripts/test_loki_readiness.sh scripts/build_api_ssm_parameters.sh scripts/check_deploy_api_workflow.sh .github/workflows/deploy-api.yml
git commit -m "feat: make Loki readiness diagnostics deployment-safe"
~~~

## Current source map

The implementation must keep these existing responsibilities separate:

| File | Current responsibility | Planned responsibility |
| --- | --- | --- |
| `ops/monitoring/smoke-check.sh:60-75` | `http_contains` performs one `curl -fsS --max-time 5` check | Keep generic checks unchanged; replace only the Loki readiness call with the bounded diagnostic state machine |
| `ops/monitoring/smoke-check.sh:108-120` | Loki query checks | Keep query checks and ordering unchanged |
| `ops/monitoring/smoke-check.sh:158-180` | Top-level readiness/query/final result flow | Call the new readiness function; preserve query continuation and final exit semantics |
| `scripts/build_api_ssm_parameters.sh:49-87` | Builds the locked EC2 command list and invokes `/home/ubuntu/monitoring/smoke-check.sh` | Add repository-source digest/content synchronization immediately before smoke invocation, inside the existing lock |
| `.github/workflows/deploy-api.yml:3-10` | Main/workflow path triggers | Include the tracked smoke source and command builder so a source change cannot bypass CD |
| `.github/workflows/deploy-api.yml:153-233` | JSON validation, SSM send, bounded poll, final status | Keep the existing send/poll contract; verify new allowlisted smoke/source markers in CI output |
| `scripts/check_deploy_api_workflow.sh:16-36,69-88` | Static workflow and generated command contract | Assert source-sync ordering, digest/readback gates, existing lock, and no unresolved placeholders |
| `scripts/check_deploy_lock_contract.py:10-29` | Shared deployment lock ordering | Run unchanged as a regression gate; do not duplicate or weaken its contract |
| `ops/monitoring/docker-compose.yml:29-43,122-125` | Loki image, localhost port, and `loki-data` volume | No changes |
| `ops/monitoring/loki/loki.yml:7-13,15-51` | Loki ring/storage/compactor configuration | No changes or inferred configuration remediation |

## Exact runtime contract

### Readiness state machine

Implement the following as a function in
`ops/monitoring/smoke-check.sh`, keeping the existing `failures` counter and
`warn`/`fail` output helpers:

1. `HEALTHY`: one readiness request returns HTTP 200 and the response body
   contains the literal `ready`. Emit no warning and return success.
2. `OBSERVING`: the first request returns another HTTP status, a transport
   error, or HTTP 200 without the marker. Capture the first diagnostic snapshot
   before any recheck.
3. Recheck at exactly 5-second intervals, at most six times after the initial
   observation (`t0+5`, `+10`, `+15`, `+20`, `+25`, `+30`). Do not use an
   unbounded retry loop. A transport error is represented as status `000`.
4. `RECOVERED`: any recheck returns HTTP 200 plus `ready` within the window.
   Capture a final snapshot, emit one `WARN`, return success, and let the
   existing Loki query checks and final smoke result continue. The warning is
   not counted as a failure.
5. `TERMINAL_FAILURE`: no valid ready response arrives by the deadline.
   Capture a final snapshot, emit one terminal failure, increment the existing
   failure counter once, and return nonzero through the existing final result.
6. Do not stop, restart, remove, replace, roll back, or reconfigure
   `bukae-api-server` or `bukae-loki` in any state.

The first readiness request must not use `curl -f`, because the body and HTTP
status of a 503 are required evidence. Keep the fixed local readiness URL and
the existing five-second per-request timeout.

### Bounded diagnostic output

At the first failure and at recovery/terminal completion, emit only these
allowlisted key/value fields, with stable names and no raw lines:

```text
LOKI_READINESS state=OBSERVING|RECOVERED|TERMINAL_FAILURE http_status=<code> elapsed_seconds=<n>
LOKI_READINESS_BODY ready_marker=<true|false> body_excerpt=<bounded-redacted-value>
LOKI_SERVICE name=<name> running=<true|false> exit_code=<code|UNKNOWN>
LOKI_CONTAINER started_at=<UTC|UNKNOWN> restart_count=<n|UNKNOWN> oom_killed=<true|false|UNKNOWN> health=<value|UNKNOWN>
LOKI_RESOURCES cpu_percent=<value|UNKNOWN> memory_usage=<value|UNKNOWN> memory_percent=<value|UNKNOWN>
LOKI_LOG_SUMMARY ring=<count|UNKNOWN> ingester=<count|UNKNOWN> compactor=<count|UNKNOWN> scheduler=<count|UNKNOWN> storage=<count|UNKNOWN> permission=<count|UNKNOWN> timeout=<count|UNKNOWN> failed=<count|UNKNOWN>
```

Additional rules:

- Include `observed_at_utc` and `elapsed_seconds` in the readiness line; UTC
  must be generated on the host, not inferred by the CI runner.
- `LOKI_READINESS_BODY` is bounded to a fixed small excerpt and redacted for
  token-like values, credentials, query strings, URLs, and identifiers. Empty
  or unavailable body is represented as `UNKNOWN`.
- `LOKI_SERVICE` is limited to existing monitoring service/container names and
  running/exit state. Use the current monitoring compose project; if its
  inspection command is unavailable, emit `UNKNOWN` rather than guessing.
- Container evidence is read-only `docker inspect` for `bukae-loki`; resource
  evidence is one bounded `docker stats --no-stream` sample.
- The recent log window is bounded and classified into the fixed categories
  above. Do not print `docker logs` lines or arbitrary Loki response bodies.
- Ring/ingester/compactor/query-scheduler probes may be added only when the
  pinned `grafana/loki:3.3.2` interface is explicitly supported by the
  implementation. An unsupported probe is `UNKNOWN`, never PASS/FAIL by
  inference. Do not change `ops/monitoring/loki/loki.yml`.
- A diagnostic command failure makes its field `UNKNOWN`; it does not turn a
  recovered readiness response into a terminal failure unless the readiness
  response itself fails the state machine.

### API and smoke behavior

The existing API, Prometheus, Grafana, query, dashboard, and log-rotation
checks remain in their current order. Only the Loki readiness call at the
top-level flow changes. The exact externally visible outcomes are:

| Scenario | Smoke output/result | API action |
| --- | --- | --- |
| First check is `200 ready` | `LOKI_READINESS state=HEALTHY with its fixed fields`; existing smoke PASS | None |
| First check is non-200, then `200 ready` within 30s | One `WARN`, `state=RECOVERED`, final smoke PASS | None |
| Non-200/transport/missing marker for all checks | One terminal `state=TERMINAL_FAILURE`, smoke exit nonzero | None; leave healthy API running |
| Source sync or host readback mismatch | Provenance failure before smoke invocation | None; leave current API state unchanged |

## TDD implementation sequence

### Step 1 — Add focused shell tests first

Create `scripts/test_loki_readiness.sh` as a dependency-free Bash harness.
It may source `ops/monitoring/smoke-check.sh` only after the smoke script's
top-level execution is placed behind its normal-script guard. Stub `curl`,
`docker`, `docker compose`, and `sleep` through a temporary `PATH`; do not
contact localhost, EC2, SSM, Loki, or any external service.

Test cases, in this order:

1. `200`/`ready` initially: one probe, no warning, no failure increment.
2. `503` then `200`/`ready` on the first recheck: exactly one warning, first
   and final evidence, success, and no mutation command in the stub trace.
3. `503` for the entire sequence: six rechecks maximum, one terminal failure,
   nonzero result, and final evidence.
4. Transport error (`000`) then recovery: same bounded recovery behavior.
5. `200` without `ready`: remains observing and cannot pass until a valid
   marker is returned.
6. Evidence command failures: fields become `UNKNOWN`; no fabricated PASS.
7. Body/log redaction and fixed category counts: token-like values, query
   strings, and IDs never appear in output.
8. First and final snapshot timestamps are UTC and the elapsed value is within
   the fixed 0–30 second window.

The test must assert exact exit/status markers and the absence of `docker stop`,
`docker rm`, `docker run`, `docker restart`, or rollback text. Keep the test
portable with Bash and core utilities already used by the repository; do not
add Bats, shunit2, Python packages, or another dependency.

### Step 2 — Implement the readiness function

Update only `ops/monitoring/smoke-check.sh`:

1. Wrap current top-level execution in `main()` and add the standard
   `[[ "${BASH_SOURCE[0]}" == "$0" ]] && main "$@"` guard so the test can
   source functions without running production checks.
2. Add the readiness state machine and snapshot helpers next to the existing
   `http_contains` helper. Keep API/Prometheus/Grafana `http_contains` behavior
   unchanged.
3. Replace only the Loki readiness invocation at current line 161 with the new
   function; preserve the query calls at current lines 173–175 and final
   `failures` handling.
4. Make every diagnostic command bounded and read-only. Use fixed output
   templates and category counts; never print raw body or log content.
5. Keep the current local URL defaults and no new runtime configuration.

Run the Step 1 harness after implementation. Expected result:
`loki readiness focused tests: PASS` with all eight cases passing.

### Step 3 — Add source verification and synchronization to the SSM builder

Update only `scripts/build_api_ssm_parameters.sh` around its existing command
template:

1. At builder start, require the tracked
   `ops/monitoring/smoke-check.sh` file, compute its SHA-256, and create a
   single-line base64 representation using repository-available core tools.
   Do not accept caller-provided source bytes or a caller-provided digest.
2. Replace the former one-line host smoke invocation with the complete
   source-sync-and-invocation template in Task 3 above. That executable block
   retains FD 9, defines every variable and stable marker, captures numeric
   owner/group, stages and validates the exact base64 bytes, chmods `0755`,
   chowns, atomically moves, reads back the digest, cleans the temporary file,
   and fails before smoke on every provenance error.
3. Keep the existing API deploy, health, lock, source-sync-and-smoke, and prune
   ordering. Do not invent an owner, silently use the old copy, or alter
   Loki/API containers.

Expected generated command markers, in order:

```text
lock acquired
API health check passed
smoke source staged
smoke source sha256 verified
smoke source installed/readback sha256 verified
/home/ubuntu/monitoring/smoke-check.sh invoked
```

No source content, secret, or raw log line may be printed by the builder or
remote command.

### Step 4 — Extend the static deployment contract test

Update `scripts/check_deploy_api_workflow.sh` without weakening its current
quoted-JSON, send-command, empty-command-id, lock, and polling assertions:

- Include `ops/monitoring/smoke-check.sh` and
  `scripts/build_api_ssm_parameters.sh` in the workflow path trigger check.
- Assert the generated command contains the exact host path, digest
  calculation, temporary staging, owner/group capture, atomic install,
  readback verification, cleanup trap, and source-sync failure marker.
- Assert source synchronization occurs before the host smoke invocation and
  after API health, while the existing deployment lock remains acquired.
- Assert no unresolved SMOKE_CHECK source marker or empty command is
  emitted, and every JSON command remains a non-empty string.
- Replace the current brittle fixed command-count assertion with structural
  phase/order assertions so adding the approved sync block cannot silently
  invalidate or bypass the contract.

Run both existing static checks unchanged in purpose:

```text
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
```

Expected output:

```text
deploy workflow contract check: PASS
deployment lock contract: PASS
```

### Step 5 — Update the deployment trigger and CI checks

Update `.github/workflows/deploy-api.yml` only as required to make the new
source authoritative:

1. Add `ops/monitoring/smoke-check.sh` and
   `scripts/build_api_ssm_parameters.sh` to the existing `main` push path
   filters. Do not add a new workflow, new AWS action, or manual SSM path.
2. Keep `scripts/check_deploy_api_workflow.sh` at the existing pre-publish
   contract step.
3. Keep the existing `test-api` gates (`test`, `postgresTest`, `bootJar`),
   Docker image identity, SSM send guard, bounded polling, and existing API
   rollback behavior unchanged.
4. Do not make a recovered Loki warning fail SSM: the remote smoke script must
   exit zero for `RECOVERED` and output the warning marker for inspection.
5. A persistent Loki readiness failure or source-sync failure must leave SSM
   non-success and stop the workflow. No workflow rerun or automatic retry is
   added.

### Step 6 — Final repository verification

From the clean implementation worktree, run in this order:

```text
bash -n ops/monitoring/smoke-check.sh
bash -n scripts/build_api_ssm_parameters.sh
bash -n scripts/check_deploy_api_workflow.sh
bash scripts/test_loki_readiness.sh
bash scripts/check_deploy_api_workflow.sh
python3 scripts/check_deploy_lock_contract.py
python3 scripts/check_agent_docs.py
cd api-server && ./gradlew --no-daemon test
cd api-server && ./gradlew --no-daemon postgresTest
cd api-server && ./gradlew --no-daemon bootJar
git diff --check
```

The three Gradle commands are existing final CI parity gates; they are not
needed to test the shell state machine but protect the unchanged API/deploy
surface. Do not run any command against production, SSM, EC2, Docker, SQL, or
AI during implementation verification.

## Final CI/CD deployment verification

After a future PR is reviewed and merged, use only the existing GitHub Actions
path. Do not run SSM manually or rerun a failed workflow.

Required CI evidence, all for the same merge SHA:

1. `test-api` success for unit tests, PostgreSQL smoke tests, and `bootJar`.
2. Deployment workflow contract PASS.
3. Docker publish success for the merge-SHA image tag.
4. SSM invocation `Status=Success` and remote output containing:

```text
SMOKE_CHECK_SOURCE_SYNC=PASS source_sha256=<non-secret-hex> installed_sha256=<same-hex>
LOKI_READINESS state=HEALTHY with fixed fields
```

   or, when readiness recovered:

```text
SMOKE_CHECK_SOURCE_SYNC=PASS source_sha256=<non-secret-hex> installed_sha256=<same-hex>
LOKI_READINESS state=RECOVERED with fixed fields
WARN LOKI readiness recovered
```

5. Existing API health, query, dashboard, and log-rotation PASS markers remain
   present. No raw Loki log lines, response bodies beyond the bounded redacted
   field, secret, payload, or user identifier may appear in the evidence.

`TERMINAL_FAILURE`, `UNKNOWN` source/readback, non-matching source digests,
missing `SMOKE_CHECK_SOURCE_SYNC=PASS`, SSM non-success, CI failure, image
publish failure, or API health failure is STOP. It requires investigation and
a new approved run; it is not retried automatically.

## Rollback and stop conditions

- Before the new smoke function runs, source sync failure stops the SSM command
  at the existing lock. The current API container is not rolled back merely
  because monitoring source synchronization failed.
- A transient Loki readiness observation that recovers within 30 seconds is a
  warning-only result and does not roll back or restart API/Loki.
- A persistent Loki readiness failure is terminal monitoring failure. Leave a
  healthy API container running, release the existing lock through its trap,
  preserve allowlisted evidence, and stop the workflow. Do not change Loki
  configuration or automatically retry deployment.
- Existing API start-command/health failure rollback remains the only API
  rollback path and is not broadened to Loki readiness failures.
- Any unresolved placeholder, failed syntax/static test, digest mismatch,
  permission/owner mismatch, raw-output regression, unexpected command order,
  or `git diff --check` failure blocks the PR.

## Expected changed-file checklist

Implementation must be limited to these files:

- `ops/monitoring/smoke-check.sh` — readiness state machine, bounded evidence,
  sourceable test guard; no API/Loki mutation.
- `scripts/test_loki_readiness.sh` — new dependency-free focused TDD harness.
- `scripts/build_api_ssm_parameters.sh` — source digest/content staging,
  atomic install/readback, and allowlisted markers inside existing lock.
- `scripts/check_deploy_api_workflow.sh` — static generated-command and trigger
  contract assertions.
- `.github/workflows/deploy-api.yml` — source path triggers only, preserving
  current CI/publish/SSM semantics.

Do not modify `ops/monitoring/loki/loki.yml`,
`ops/monitoring/docker-compose.yml`, API Java/Gradle files, database files,
AI/frontend files, secrets, or production host state.

## Plan self-review

- The approved 200/`ready`, 5-second, 30-second, WARN recovery, terminal
  failure, and no-API-rollback contract is explicit and appears in both tests
  and deployment outcomes.
- The first-failure fields include UTC timestamp, status/body, services,
  restart/OOM, bounded allowlisted logs, and CPU/RAM; unknown evidence is not
  promoted to PASS.
- Host source synchronization is content-addressed, owner-preserving,
  atomic, read-back verified, and ordered before smoke invocation under the
  existing lock.
- No Loki configuration guess, new external dependency, production command,
  or automatic deployment retry is hidden in the plan.
- Existing API health rollback remains distinct from Loki diagnostic failure.
- The plan is based on fresh `origin/main`, names every intended changed file,
  gives TDD cases and commands, defines exact output/stop conditions, and
  excludes the dirty main worktree.
