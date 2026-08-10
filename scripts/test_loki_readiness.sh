#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "$BASH_SOURCE")/.." && pwd)
SMOKE_SCRIPT="$ROOT_DIR/ops/monitoring/smoke-check.sh"
TEST_TMP=$(mktemp -d /tmp/bukae-loki-readiness.XXXXXX)
CURL_ERR_FILE="$TEST_TMP/curl.err"
DOCKER_TRACE="$TEST_TMP/docker.trace"
CURL_TRACE="$TEST_TMP/curl.trace"
CURL_COUNTER_FILE="$TEST_TMP/curl.counter"
trap 'rm -rf "$TEST_TMP"' EXIT

fail_test() {
  printf 'loki readiness focused tests: FAIL: %s\n' "$1" >&2
  exit 1
}

assert_contains() {
  grep -Fq "$2" "$1" || fail_test "missing [$2]"
}

assert_not_contains() {
  ! grep -Fq "$2" "$1" || fail_test "unexpected [$2]"
}

assert_count() {
  local actual
  actual=$(grep -Fc "$2" "$1" || true)
  [[ "$actual" == "$3" ]] || fail_test "expected $3 occurrences of [$2], got $actual"
}

curl() {
  local output_file= item status body call_index
  while (( $# > 0 )); do
    case "$1" in
      -o) output_file="$2"; shift 2 ;;
      -w|--max-time) shift 2 ;;
      *) shift ;;
    esac
  done
  call_index=$(cat "$CURL_COUNTER_FILE")
  item="${CURL_SEQUENCE[$call_index]:-503|not-ready}"
  printf '%s\n' $((call_index + 1)) > "$CURL_COUNTER_FILE"
  printf 'curl\n' >> "$CURL_TRACE"
  status=$(printf '%s' "$item" | cut -d'|' -f1)
  body=$(printf '%s' "$item" | cut -d'|' -f2-)
  if [[ "$status" == 000 ]]; then
    return 1
  fi
  printf '%s' "$body" > "$output_file"
  printf '%s' "$status"
}

sleep() {
  SLEEP_CALLS=$((SLEEP_CALLS + 1))
}

sudo() {
  if [[ "$1" == -n ]]; then
    shift
  fi
  "$@"
}

docker() {
  printf 'docker %s\n' "$*" >> "$DOCKER_TRACE"
  [[ "$EVIDENCE_MODE" == normal ]] || return 1
  case "$1" in
    inspect)
      if [[ "$*" == *'.State.Running'* ]]; then
        printf 'true|0'
      else
        printf '2026-08-10T00:00:00Z|0|false|healthy'
      fi
      ;;
    stats) printf '1.2%%|92MiB / 1GiB|9.2%%' ;;
    logs) printf '%s\n' "$LOKI_LOGS" ;;
    *) return 1 ;;
  esac
}

run_case() {
  local name="$1" expected_exit="$2" sequence="$3" evidence_mode="$4"
  local output actual_exit
  output="$TEST_TMP/$name.out"
  IFS=, read -r -a CURL_SEQUENCE <<< "$sequence"
  CURL_TRACE="$TEST_TMP/$name.curl.trace"
  CURL_COUNTER_FILE="$TEST_TMP/$name.curl.counter"
  : > "$CURL_TRACE"
  printf '0\n' > "$CURL_COUNTER_FILE"
  SLEEP_CALLS=0
  EVIDENCE_MODE="$evidence_mode"
  failures=0
  : > "$DOCKER_TRACE"
  : > "$CURL_ERR_FILE"
  if check_loki_readiness > "$output" 2>&1; then
    actual_exit=0
  else
    actual_exit=$?
  fi
  [[ "$actual_exit" == "$expected_exit" ]] || fail_test "$name exit=$actual_exit"
  if [[ "$expected_exit" == 1 ]]; then
    [[ "$failures" == 1 ]] || fail_test "$name failure-count=$failures"
  else
    [[ "$failures" == 0 ]] || fail_test "$name failure-count=$failures"
  fi
  if grep -Eq 'docker (stop|rm|run|restart)' "$DOCKER_TRACE"; then
    fail_test "$name invoked a Docker mutation"
  fi
}

LOKI_URL=http://127.0.0.1:3100
LOKI_LOGS=$'ring failed\npermission denied\nscheduler timeout\nstorage error'
source "$SMOKE_SCRIPT"
CURL_ERR_FILE="$TEST_TMP/curl.err"
: > "$CURL_ERR_FILE"

run_case healthy 0 '200|ready' normal
assert_count "$TEST_TMP/healthy.out" 'LOKI_READINESS state=HEALTHY' 1
assert_count "$TEST_TMP/healthy.out" '[WARN]' 0
[[ "$(cat "$CURL_COUNTER_FILE")" == 1 ]] || fail_test healthy-probe-count

run_case recovered 0 '503|starting,200|ready' normal
assert_count "$TEST_TMP/recovered.out" 'LOKI_READINESS state=OBSERVING' 1
assert_count "$TEST_TMP/recovered.out" 'LOKI_READINESS state=RECOVERED' 1
assert_count "$TEST_TMP/recovered.out" '[WARN]' 1
[[ "$(cat "$CURL_COUNTER_FILE")" == 2 && "$SLEEP_CALLS" == 1 ]] || fail_test recovery-bound

run_case terminal 1 '503|x,503|x,503|x,503|x,503|x,503|x,503|x' normal
assert_count "$TEST_TMP/terminal.out" 'LOKI_READINESS state=TERMINAL_FAILURE' 1
[[ "$(cat "$CURL_COUNTER_FILE")" == 7 && "$SLEEP_CALLS" == 6 ]] || fail_test terminal-bound

run_case transport 0 '000|,200|ready' normal
assert_count "$TEST_TMP/transport.out" 'http_status=000' 1
assert_count "$TEST_TMP/transport.out" 'LOKI_READINESS state=RECOVERED' 1

run_case missing-marker 0 '200|warming,200|ready' normal
assert_count "$TEST_TMP/missing-marker.out" 'ready_marker_present=false' 1
assert_count "$TEST_TMP/missing-marker.out" 'LOKI_READINESS state=RECOVERED' 1

run_case evidence-unknown 0 '503|starting,200|ready' fail
assert_contains "$TEST_TMP/evidence-unknown.out" 'LOKI_SERVICE name=UNKNOWN'
assert_contains "$TEST_TMP/evidence-unknown.out" 'LOKI_CONTAINER started_at=UNKNOWN'
assert_contains "$TEST_TMP/evidence-unknown.out" 'LOKI_RESOURCES cpu_percent=UNKNOWN'
assert_contains "$TEST_TMP/evidence-unknown.out" 'LOKI_LOG_SUMMARY ring=UNKNOWN'

run_case redaction 0 '503|token-secret-123456789 password=hunter2 https://example.test/path?user=user-id-987654321,200|ready' normal
assert_not_contains "$TEST_TMP/redaction.out" token-secret-123456789
assert_not_contains "$TEST_TMP/redaction.out" hunter2
assert_not_contains "$TEST_TMP/redaction.out" https://example.test
assert_contains "$TEST_TMP/redaction.out" 'LOKI_LOG_SUMMARY ring=1'
assert_contains "$TEST_TMP/redaction.out" 'permission=1'
assert_contains "$TEST_TMP/redaction.out" 'timeout=1'
assert_contains "$TEST_TMP/redaction.out" 'failed=2'
grep -Eq 'observed_at_utc=[0-9]{4}-[0-9]{2}-[0-9]{2}T[0-9]{2}:[0-9]{2}:[0-9]{2}Z' "$TEST_TMP/redaction.out" || fail_test missing-utc
grep -Eq 'elapsed_seconds=([0-9]|[12][0-9]|30)' "$TEST_TMP/redaction.out" || fail_test elapsed-out-of-range

cleanup_curl_err_file
printf 'loki readiness focused tests: PASS\n'
