#!/usr/bin/env bash
set -euo pipefail

ROOT_DIR=$(cd "$(dirname "$BASH_SOURCE")/.." && pwd)
ALLOY_CONFIG="$ROOT_DIR/ops/monitoring/alloy/api.alloy"
SMOKE_SCRIPT="$ROOT_DIR/ops/monitoring/smoke-check.sh"
DASHBOARD="$ROOT_DIR/ops/monitoring/grafana/dashboards/bukae-failure-investigation.json"
TEST_TMP=$(mktemp -d /tmp/bukae-alloy-worker-observability.XXXXXX)
trap 'rm -rf "$TEST_TMP"' EXIT

fail_test() {
  printf 'alloy worker observability contract: FAIL: %s\n' "$1" >&2
  exit 1
}

require_literal() {
  grep -Fq "$2" "$1" || fail_test "missing [$2]"
}

require_absent() {
  ! grep -Fq "$2" "$1" || fail_test "unexpected [$2]"
}

assert_marker() {
  local expected="$1" output="$2" before_failures="$3" actual_exit
  if query_loki_worker_observability >"$output" 2>&1; then
    actual_exit=0
  else
    actual_exit=$?
  fi
  [[ "$actual_exit" == 0 ]] || fail_test "worker query exit=$actual_exit"
  [[ "$failures" == "$before_failures" ]] || fail_test 'worker query changed failures'
  require_literal "$output" "$expected"
}

require_literal "$ALLOY_CONFIG" 'bukae-ai-worker'
require_literal "$ALLOY_CONFIG" 'replacement   = "bukae-ai-worker"'
require_literal "$ALLOY_CONFIG" 'replacement   = "worker"'
require_literal "$ALLOY_CONFIG" 'replacement  = "api"'
require_literal "$ALLOY_CONFIG" 'replacement  = "docker"'

jq -e '
  .templating.list[]
  | select(.name == "reference_analysis_id")
  | .type == "textbox"
    and .query == "^$"
    and .current.value == "^$"
    and .regex == "^(?:\\^\\$|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12})$"
' "$DASHBOARD" >/dev/null || fail_test 'reference analysis ID variable contract'

WORKER_LOGQL='{service="bukae-ai-worker",host_role="api",source="docker",log_type="worker"} |~ "${reference_analysis_id:raw}"'
jq -e --arg expected "$WORKER_LOGQL" '
  any(.panels[]?; any(.targets[]?; .expr == $expected))
' "$DASHBOARD" >/dev/null || fail_test 'worker analysis LogQL body filter'

if jq -e '
  [.. | strings
   | select(test("\\{[^}]*\\b(reference_analysis_id|analysis_id|workflow_id|project_id|run_id|trace_id|user_id|email)\\s*="))]
  | length == 0
' "$DASHBOARD" >/dev/null; then
  :
else
  fail_test 'high-cardinality selector label'
fi

curl() {
  if [[ "$WORKER_CURL_MODE" == timeout ]]; then
    return 28
  fi
  printf '%s' "$WORKER_CURL_BODY"
}

source "$SMOKE_SCRIPT"

failures=0
WORKER_CURL_MODE=success
WORKER_CURL_BODY='{"status":"success","data":{"resultType":"vector","result":[{"metric":{},"value":[1710000000,"2"]}]}}'
assert_marker 'AI_WORKER_LOG_OBSERVABILITY=PASS' "$TEST_TMP/nonzero.out" 0

WORKER_CURL_BODY='{"status":"success","data":{"resultType":"vector","result":[{"metric":{},"value":[1710000000,"0"]}]}}'
assert_marker 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=WORKER_LOG_STREAM_ABSENT' "$TEST_TMP/zero.out" 0

WORKER_CURL_BODY='{"status":"error","data":{"resultType":"vector","result":[]}}'
assert_marker 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=LOKI_QUERY' "$TEST_TMP/non-success.out" 0

WORKER_CURL_BODY='{"status":"success","data":{"resultType":"vector","result":[]}}'
assert_marker 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=LOKI_QUERY' "$TEST_TMP/malformed.out" 0

WORKER_CURL_MODE=timeout
assert_marker 'AI_WORKER_LOG_OBSERVABILITY=BLOCKED reason=LOKI_TRANSPORT' "$TEST_TMP/timeout.out" 0

printf 'alloy worker observability contract: PASS\n'
