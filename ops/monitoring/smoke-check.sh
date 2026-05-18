#!/usr/bin/env bash
set -euo pipefail

API_BASE_URL="${API_BASE_URL:-http://127.0.0.1:8080}"
PROMETHEUS_URL="${PROMETHEUS_URL:-http://127.0.0.1:9090}"
GRAFANA_URL="${GRAFANA_URL:-http://127.0.0.1:3000}"
LOKI_URL="${LOKI_URL:-http://127.0.0.1:3100}"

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

require_command() {
  if ! command -v "$1" >/dev/null 2>&1; then
    fail "required command missing: $1"
  fi
}

http_contains() {
  local name="$1"
  local url="$2"
  local needle="$3"

  local body
  if ! body="$(curl -fsS --max-time 5 "$url" 2>/tmp/bukae-monitoring-smoke-curl.err)"; then
    fail "$name unreachable: $url ($(cat /tmp/bukae-monitoring-smoke-curl.err))"
    return
  fi
  if [[ "$body" == *"$needle"* ]]; then
    ok "$name reachable"
  else
    fail "$name response did not contain expected marker: $needle"
  fi
}

http_status_in() {
  local name="$1"
  local url="$2"
  shift 2
  local expected=("$@")

  local status
  status="$(curl -sS -o /dev/null -w '%{http_code}' --max-time 5 "$url" || true)"
  for candidate in "${expected[@]}"; do
    if [[ "$status" == "$candidate" ]]; then
      ok "$name returned expected HTTP $status"
      return
    fi
  done
  fail "$name returned unexpected HTTP $status; expected one of: ${expected[*]}"
}

query_prometheus() {
  local query="$1"
  local body
  if ! body="$(curl -G -fsS --max-time 5 "$PROMETHEUS_URL/api/v1/query" --data-urlencode "query=$query")"; then
    fail "Prometheus query failed: $query"
    return
  fi
  if [[ "$body" == *'"status":"success"'* ]]; then
    ok "Prometheus query success: $query"
  else
    fail "Prometheus query did not return success: $query"
  fi
}

query_loki() {
  local query="$1"
  local body
  if ! body="$(curl -G -fsS --max-time 5 "$LOKI_URL/loki/api/v1/query" --data-urlencode "query=$query")"; then
    fail "Loki query failed: $query"
    return
  fi
  if [[ "$body" == *'"status":"success"'* ]]; then
    ok "Loki query success: $query"
  else
    fail "Loki query did not return success: $query"
  fi
}

check_api_docker_log_rotation() {
  if ! command -v docker >/dev/null 2>&1; then
    warn "docker command missing; skipping API Docker log rotation check"
    return
  fi
  if ! sudo -n true >/dev/null 2>&1; then
    warn "passwordless sudo unavailable; skipping API Docker log rotation check"
    return
  fi

  local log_config
  log_config="$(sudo docker inspect \
    --format '{{.HostConfig.LogConfig.Type}} {{index .HostConfig.LogConfig.Config "max-size"}} {{index .HostConfig.LogConfig.Config "max-file"}}' \
    bukae-api-server 2>/dev/null || true)"
  if [[ "$log_config" == "json-file "* ]] && [[ "$log_config" != "json-file <no value> <no value>" ]]; then
    ok "API Docker log rotation configured: $log_config"
  else
    fail "API Docker log rotation is not configured: ${log_config:-container not found}"
  fi
}

require_command curl

if (( failures > 0 )); then
  exit "$failures"
fi

http_contains "API health" "$API_BASE_URL/actuator/health" '"status":"UP"'
http_contains "Prometheus readiness" "$PROMETHEUS_URL/-/ready" 'Prometheus Server is Ready'
http_contains "Grafana health" "$GRAFANA_URL/api/health" '"database"'
http_contains "Loki readiness" "$LOKI_URL/ready" 'ready'
http_status_in "Spring admin monitoring guard" "$API_BASE_URL/admin/monitoring" 401 403

query_prometheus 'up{job="api-server"}'
query_prometheus 'up{job="gpu-node"}'
query_prometheus 'up{job="bukae-ai-worker"}'
query_prometheus 'container_memory_working_set_bytes{job="api-cadvisor",name=~".*bukae-api-server.*"} or container_memory_working_set_bytes{job="api-cadvisor",container_label_com_docker_compose_service="bukae-api-server"} or container_memory_working_set_bytes{job="api-cadvisor",container_label_org_label_schema_name="bukae-api-server"}'
query_loki 'sum(count_over_time({service="api-server"}[5m]))'
check_api_docker_log_rotation

if (( failures > 0 )); then
  printf '[RESULT] monitoring smoke failed: failures=%s\n' "$failures"
  exit "$failures"
fi

printf '[RESULT] monitoring smoke passed\n'
