#!/usr/bin/env bash
set -euo pipefail

WORKER_LOG_FILE="${WORKER_LOG_FILE:-/home/bukae/bukae-ai/logs/bukae-ai-temporal.log}"
TEMPORAL_LOG_FILE="${TEMPORAL_LOG_FILE:-/home/bukae/temporal/logs/temporal.log}"
ALLOY_LOG_FILE="${ALLOY_LOG_FILE:-/home/bukae/monitoring/logs/alloy.log}"
LOKI_TUNNEL_READY_URL="${LOKI_TUNNEL_READY_URL:-http://127.0.0.1:13100/ready}"
WORKER_METRICS_URL="${WORKER_METRICS_URL:-http://127.0.0.1:9808/metrics}"
NODE_EXPORTER_URL="${NODE_EXPORTER_URL:-http://127.0.0.1:9100/metrics}"
DCGM_EXPORTER_URL="${DCGM_EXPORTER_URL:-http://127.0.0.1:9400/metrics}"

failures=0

ok() {
  printf '[OK] %s\n' "$1"
}

warn() {
  printf '[WARN] %s\n' "$1"
}

fail() {
  printf '[FAIL] %s\n' "$1"
  failures=$((failures + 1))
}

check_file() {
  local label="$1"
  local path="$2"
  if [[ -f "$path" ]]; then
    ok "$label exists: $path"
  else
    fail "$label missing: $path"
  fi
}

check_optional_file() {
  local label="$1"
  local path="$2"
  if [[ -f "$path" ]]; then
    ok "$label exists: $path"
  else
    warn "$label missing: $path"
  fi
}

check_http() {
  local label="$1"
  local url="$2"
  local marker="$3"
  local body
  if ! body="$(curl -fsS --max-time 5 "$url" 2>/tmp/bukae-gpu-runtime-curl.err)"; then
    fail "$label unreachable: $url ($(cat /tmp/bukae-gpu-runtime-curl.err))"
    return
  fi
  if [[ "$body" == *"$marker"* ]]; then
    ok "$label reachable"
  else
    fail "$label response missing marker: $marker"
  fi
}

if ! command -v curl >/dev/null 2>&1; then
  fail "required command missing: curl"
  exit "$failures"
fi

check_file "worker log" "$WORKER_LOG_FILE"
check_file "Temporal log" "$TEMPORAL_LOG_FILE"
check_optional_file "Alloy log" "$ALLOY_LOG_FILE"

if pgrep -f 'alloy.*config|alloy.*run' >/dev/null 2>&1; then
  ok "Alloy process is running"
else
  fail "Alloy process is not running"
fi

check_http "Loki push tunnel" "$LOKI_TUNNEL_READY_URL" 'ready'
check_http "worker metrics exporter" "$WORKER_METRICS_URL" 'bukae_'
check_http "node exporter" "$NODE_EXPORTER_URL" 'node_'
check_http "DCGM exporter" "$DCGM_EXPORTER_URL" 'DCGM_'

if (( failures > 0 )); then
  printf '[RESULT] GPU monitoring runtime check failed: failures=%s\n' "$failures"
  exit "$failures"
fi

printf '[RESULT] GPU monitoring runtime check passed\n'
